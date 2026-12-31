package dev.p01t3rphone;

import com.mojang.blaze3d.platform.NativeImage;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

/**
 * Talks to the Spotify app running on this computer, through the computer's own media controls: on Windows the
 * system media controls (the ones behind the volume flyout), on macOS Spotify's AppleScript, on Linux MPRIS
 * (playerctl). No Spotify account login is involved. Polled once a second while the phone's Spotify app is open.
 */
final class SpotifyBridge {
    /** What's playing. repeat: 0 off, 1 all, 2 one. {@code at}: when pos was true (ms). */
    record State(boolean running, boolean track, String title, String artist, String album, double pos, double dur,
                 boolean playing, boolean shuffle, int repeat, long at) {
        static final State NONE = new State(false, false, "", "", "", 0, 0, false, false, 0, 0);

        /** The position now, moving on while it plays. */
        double now() {
            double p = pos + (playing ? (Util.getMillis() - at) / 1000.0 : 0);
            return dur > 0 ? Math.max(0, Math.min(dur, p)) : Math.max(0, p);
        }
    }

    static final Identifier ART = Identifier.fromNamespaceAndPath(Phone.ID, "spotify_art");
    private static final Path ART_DIR = FabricLoader.getInstance().getConfigDir().resolve("p01t3rphone_spotify");
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NORMAL).build();

    static volatile State state = State.NONE;
    /** A first answer has come in since the app was opened. */
    static volatile boolean known;
    static volatile boolean hasArt;
    private static volatile long wantedAt;
    private static volatile String artKey = "";
    private static String artFailed = "";
    private static final LinkedBlockingQueue<String> commands = new LinkedBlockingQueue<>();
    private static Thread worker;
    private static Platform.Dyn artTex;

    // Windows: one PowerShell kept running, answering a line per command
    private static Process ps;
    private static Writer psIn;
    private static BufferedReader psOut;
    private static boolean hooked;

    private enum Os { WINDOWS, MAC, LINUX, OTHER }

    private static final Os OS = switch (Util.getPlatform()) {
        case WINDOWS -> Os.WINDOWS;
        case OSX -> Os.MAC;
        case LINUX -> Os.LINUX;
        default -> Os.OTHER;
    };

    private SpotifyBridge() {
    }

    static boolean supported() {
        return OS != Os.OTHER;
    }

    /** The app is on screen: keep the information coming. */
    static void wanted() {
        wantedAt = Util.getMillis();
        if (worker == null || !worker.isAlive()) {
            worker = new Thread(SpotifyBridge::run, "p01t3rphone spotify");
            worker.setDaemon(true);
            worker.start();
        }
    }

    /** play, next, prev, shuffle, repeat, seek N, open, focus */
    static void command(String c) {
        commands.offer(c);
        wanted();
    }

    private static void run() {
        while (Util.getMillis() - wantedAt < 3000) {
            try {
                String c = commands.poll(state.running ? 1000 : 1500, TimeUnit.MILLISECONDS);
                if (c != null) {
                    act(c);
                    Thread.sleep(150);   // let the player catch up before asking again
                }
                poll();
            } catch (InterruptedException e) {
                return;
            } catch (Throwable t) {
                Phone.LOG.warn("Spotify: {}", t.toString());
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }
        known = false;
    }

    // ------------------------------------------------------------------ asking

    private static void poll() throws Exception {
        State s = switch (OS) {
            case WINDOWS -> pollWindows();
            case MAC -> pollMac();
            case LINUX -> pollLinux();
            default -> State.NONE;
        };
        state = s;
        known = true;
    }

    private static State pollWindows() throws Exception {
        String[] f = powershell("state").split("\t", -1);
        if (f.length < 3 || !f[0].equals("state")) return State.NONE;
        boolean running = f[1].equalsIgnoreCase("True");
        if (!f[2].equalsIgnoreCase("True") || f.length < 13) return new State(running, false, "", "", "", 0, 0, false, false, 0, Util.getMillis());
        double pos = num(f[6]), dur = num(f[7]), age = num(f[8]);
        boolean playing = f[9].equalsIgnoreCase("True");
        if (playing && age > 0 && age < 3600) pos += age;   // Windows only says where it was when it last updated
        int repeat = f[11].equalsIgnoreCase("List") ? 1 : f[11].equalsIgnoreCase("Track") ? 2 : 0;
        if (f[12].startsWith("!")) {   // Windows couldn't hand over the cover: say why (once per song)
            String key = f[3] + "|" + f[4] + "|" + f[5];
            if (!key.equals(artFailed)) Phone.LOG.warn("Spotify cover: {}", f[12].substring(1));
            artFailed = key;
        } else if (!f[12].isEmpty()) loadArtFile(Path.of(f[12]), f[3] + "|" + f[4] + "|" + f[5]);
        return new State(true, true, f[3], f[4], f[5], pos, dur, playing, f[10].equalsIgnoreCase("True"), repeat, Util.getMillis());
    }

    private static State pollMac() throws Exception {
        String script = """
                if application "Spotify" is running then
                  tell application "Spotify"
                    if player state is stopped then return "running" & tab & "false"
                    set t to current track
                    return "running" & tab & "true" & tab & (name of t) & tab & (artist of t) & tab & (album of t) & tab & (artwork url of t) & tab & (player position as text) & tab & ((duration of t) / 1000 as text) & tab & (player state as text) & tab & (shuffling as text) & tab & (repeating as text)
                  end tell
                else
                  return "stopped"
                end if""";
        String[] f = run(List.of("osascript", "-e", script)).trim().split("\t", -1);
        if (!f[0].equals("running")) return State.NONE;
        if (f.length < 11 || !f[1].equals("true")) return new State(true, false, "", "", "", 0, 0, false, false, 0, Util.getMillis());
        loadArtUrl(f[5], f[2] + "|" + f[3] + "|" + f[4]);
        return new State(true, true, f[2], f[3], f[4], num(f[6]), num(f[7]), f[8].equals("playing"), f[9].equals("true"),
                f[10].equals("true") ? 1 : 0, Util.getMillis());
    }

    private static State pollLinux() throws Exception {
        boolean running = !run(List.of("pgrep", "-x", "spotify")).isBlank();
        if (!running) return State.NONE;
        String meta = run(List.of("playerctl", "-p", "spotify", "metadata", "--format",
                "{{status}}\t{{title}}\t{{artist}}\t{{album}}\t{{mpris:artUrl}}\t{{position}}\t{{mpris:length}}")).trim();
        String[] f = meta.split("\t", -1);
        if (f.length < 7 || f[1].isEmpty()) return new State(true, false, "", "", "", 0, 0, false, false, 0, Util.getMillis());
        String shuffle = run(List.of("playerctl", "-p", "spotify", "shuffle")).trim(), loop = run(List.of("playerctl", "-p", "spotify", "loop")).trim();
        loadArtUrl(f[4], f[1] + "|" + f[2] + "|" + f[3]);
        int repeat = loop.equalsIgnoreCase("Playlist") ? 1 : loop.equalsIgnoreCase("Track") ? 2 : 0;
        return new State(true, true, f[1], f[2], f[3], num(f[5]) / 1e6, num(f[6]) / 1e6, f[0].equalsIgnoreCase("Playing"),
                shuffle.equalsIgnoreCase("On"), repeat, Util.getMillis());
    }

    // ------------------------------------------------------------------ doing

    private static void act(String c) throws Exception {
        String[] a = c.split(" ");
        switch (a[0]) {
            case "open", "focus" -> {   // start it, or bring it to the front
                switch (OS) {
                    case WINDOWS -> new ProcessBuilder("explorer.exe", "spotify:").start();
                    case MAC -> new ProcessBuilder("open", "-a", "Spotify").start();
                    case LINUX -> {
                        if (a[0].equals("focus") && tryRun(List.of("wmctrl", "-a", "Spotify"))) return;
                        if (!tryStart(List.of("spotify"))) tryStart(List.of("xdg-open", "spotify:"));
                    }
                    default -> {
                    }
                }
                return;
            }
            default -> {
            }
        }
        if (!state.running) return;
        switch (OS) {
            case WINDOWS -> powershell(c);
            case MAC -> {
                String verb = switch (a[0]) {
                    case "play" -> "playpause";
                    case "next" -> "next track";
                    case "prev" -> "previous track";
                    case "shuffle" -> "set shuffling to not shuffling";
                    case "repeat" -> "set repeating to not repeating";
                    case "seek" -> "set player position to " + (int) num(a.length > 1 ? a[1] : "0");
                    default -> null;
                };
                if (verb != null) run(List.of("osascript", "-e", "tell application \"Spotify\" to " + verb));
            }
            case LINUX -> {
                List<String> cmd = new ArrayList<>(List.of("playerctl", "-p", "spotify"));
                switch (a[0]) {
                    case "play" -> cmd.add("play-pause");
                    case "next" -> cmd.add("next");
                    case "prev" -> cmd.add("previous");
                    case "shuffle" -> cmd.addAll(List.of("shuffle", "Toggle"));
                    case "repeat" -> cmd.addAll(List.of("loop", state.repeat == 0 ? "Playlist" : state.repeat == 1 ? "Track" : "None"));
                    case "seek" -> cmd.addAll(List.of("position", String.valueOf((int) num(a.length > 1 ? a[1] : "0"))));
                    default -> {
                        return;
                    }
                }
                run(cmd);
            }
            default -> {
            }
        }
    }

    // ------------------------------------------------------------------ Windows

    private static final String SCRIPT = """
            $ErrorActionPreference = 'SilentlyContinue'
            [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
            Add-Type -AssemblyName System.Runtime.WindowsRuntime
            $asTask = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object { $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]
            function Await($op, [Type]$t) { $task = $asTask.MakeGenericMethod($t).Invoke($null, @($op)); $task.Wait(-1) | Out-Null; $task.Result }
            [void][Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType = WindowsRuntime]
            [void][Windows.Media.MediaPlaybackAutoRepeatMode, Windows.Media, ContentType = WindowsRuntime]
            [void][Windows.Storage.Streams.IRandomAccessStreamWithContentType, Windows.Storage.Streams, ContentType = WindowsRuntime]
            [void][Windows.Storage.Streams.DataReader, Windows.Storage.Streams, ContentType = WindowsRuntime]
            $mgr = Await ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]::RequestAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager])
            function Clean($v) { if ($null -eq $v) { return '' }; return ([string]$v -replace "[`t`r`n]", ' ') }
            $lastKey = ''
            $n = 0
            while ($true) {
              $line = [Console]::In.ReadLine()
              if ($null -eq $line) { break }
              $a = $line.Split(' ')
              $s = $null
              foreach ($x in $mgr.GetSessions()) { if ($x.SourceAppUserModelId -like '*Spotify*') { $s = $x; break } }
              $running = [bool](Get-Process -Name Spotify -ErrorAction SilentlyContinue)
              if ($a[0] -eq 'state') {
                if ($null -eq $s) { [Console]::Out.WriteLine("state`t$running`tFalse"); [Console]::Out.Flush(); continue }
                $p = Await ($s.TryGetMediaPropertiesAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties])
                $tl = $s.GetTimelineProperties()
                $pb = $s.GetPlaybackInfo()
                $playing = $pb.PlaybackStatus -eq [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionPlaybackStatus]::Playing
                $age = ([DateTimeOffset]::Now - $tl.LastUpdatedTime).TotalSeconds
                $key = (Clean $p.Title) + '|' + (Clean $p.Artist) + '|' + (Clean $p.AlbumTitle)
                $art = ''
                if ($key -ne $lastKey -and $null -ne $p.Thumbnail) {
                  $n = ($n + 1) % 4
                  $file = Join-Path $ART_DIR ("art" + $n + ".img")
                  try {
                    $rs = Await ($p.Thumbnail.OpenReadAsync()) ([Windows.Storage.Streams.IRandomAccessStreamWithContentType])
                    if ($null -eq $rs) { throw 'no cover stream' }
                    $size = [uint32]$rs.Size
                    if ($size -eq 0) { throw 'empty cover' }
                    $reader = [Windows.Storage.Streams.DataReader]::new($rs.GetInputStreamAt(0))
                    $loaded = Await ($reader.LoadAsync($size)) ([uint32])
                    $bytes = New-Object byte[] $loaded
                    $reader.ReadBytes($bytes)
                    [System.IO.File]::WriteAllBytes($file, $bytes)
                    $reader.Dispose()
                    $rs.Dispose()
                    $art = $file
                    $lastKey = $key
                  } catch {
                    try {   # the other way of reading it
                      $rs = Await ($p.Thumbnail.OpenReadAsync()) ([Windows.Storage.Streams.IRandomAccessStreamWithContentType])
                      $stream = [System.IO.WindowsRuntimeStreamExtensions]::AsStreamForRead($rs)
                      $fs = [System.IO.File]::Create($file)
                      $stream.CopyTo($fs)
                      $fs.Close()
                      $stream.Close()
                      $art = $file
                      $lastKey = $key
                    } catch { $art = '!' + (Clean $_.Exception.Message) }
                  }
                }
                $out = @('state', $running, 'True', (Clean $p.Title), (Clean $p.Artist), (Clean $p.AlbumTitle),
                  $tl.Position.TotalSeconds.ToString([Globalization.CultureInfo]::InvariantCulture),
                  $tl.EndTime.TotalSeconds.ToString([Globalization.CultureInfo]::InvariantCulture),
                  $age.ToString([Globalization.CultureInfo]::InvariantCulture), $playing, $pb.IsShuffleActive, $pb.AutoRepeatMode, $art) -join "`t"
                [Console]::Out.WriteLine($out)
                [Console]::Out.Flush()
                continue
              }
              if ($null -ne $s) {
                $pb = $s.GetPlaybackInfo()
                switch ($a[0]) {
                  'play' { Await ($s.TryTogglePlayPauseAsync()) ([bool]) | Out-Null }
                  'next' { Await ($s.TrySkipNextAsync()) ([bool]) | Out-Null }
                  'prev' { Await ($s.TrySkipPreviousAsync()) ([bool]) | Out-Null }
                  'shuffle' { Await ($s.TryChangeShuffleActiveAsync(-not [bool]$pb.IsShuffleActive)) ([bool]) | Out-Null }
                  'repeat' {
                    $m = [Windows.Media.MediaPlaybackAutoRepeatMode]::List
                    if ($pb.AutoRepeatMode -eq [Windows.Media.MediaPlaybackAutoRepeatMode]::List) { $m = [Windows.Media.MediaPlaybackAutoRepeatMode]::Track }
                    elseif ($pb.AutoRepeatMode -eq [Windows.Media.MediaPlaybackAutoRepeatMode]::Track) { $m = [Windows.Media.MediaPlaybackAutoRepeatMode]::None }
                    Await ($s.TryChangeAutoRepeatModeAsync($m)) ([bool]) | Out-Null
                  }
                  'seek' { Await ($s.TryChangePlaybackPositionAsync([long]([double]::Parse($a[1], [Globalization.CultureInfo]::InvariantCulture) * 10000000))) ([bool]) | Out-Null }
                }
              }
              [Console]::Out.WriteLine('ok')
              [Console]::Out.Flush()
            }
            """;

    private static String powershell(String command) throws Exception {
        if (ps == null || !ps.isAlive()) {
            Files.createDirectories(ART_DIR);
            String dir = ART_DIR.toAbsolutePath().toString().replace("'", "''");
            String script = "$ART_DIR = '" + dir + "'\n" + SCRIPT;
            String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
            ps = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-EncodedCommand", encoded)
                    .redirectErrorStream(false).start();
            psIn = new OutputStreamWriter(ps.getOutputStream(), StandardCharsets.UTF_8);
            psOut = new BufferedReader(new InputStreamReader(ps.getInputStream(), StandardCharsets.UTF_8));
            Thread drain = new Thread(() -> {   // nothing reads PowerShell's errors, so they mustn't fill up
                try (var err = ps.getErrorStream()) {
                    err.transferTo(java.io.OutputStream.nullOutputStream());
                } catch (Exception ignored) {
                }
            }, "p01t3rphone spotify errors");
            drain.setDaemon(true);
            drain.start();
            if (!hooked) {   // once, not for every PowerShell started
                hooked = true;
                Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                    if (ps != null) ps.destroy();
                }));
            }
        }
        psIn.write(command + "\n");
        psIn.flush();
        var stuck = stopAfter(ps, 30);   // no answer: closed, and started again next time
        String line = psOut.readLine();
        stuck.cancel(false);
        if (line != null) line = line.replace("\uFEFF", "");   // a byte-order mark can come first
        if (line == null) {
            ps.destroy();
            ps = null;
            return "";
        }
        return line;
    }

    // ------------------------------------------------------------------ helpers

    private static double num(String s) {
        try {
            return Double.parseDouble(s.trim().replace(',', '.'));
        } catch (Exception e) {
            return 0;
        }
    }

    /** Closes a program that hasn't answered in {@code seconds} (cancel it once it has). */
    private static java.util.concurrent.CompletableFuture<Void> stopAfter(Process p, int seconds) {
        return java.util.concurrent.CompletableFuture.runAsync(p::destroyForcibly, java.util.concurrent.CompletableFuture.delayedExecutor(seconds, TimeUnit.SECONDS));
    }

    /** Runs a program and returns what it printed ("" if it couldn't run or took too long). */
    private static String run(List<String> cmd) {
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            var stuck = stopAfter(p, 5);
            byte[] out = p.getInputStream().readAllBytes();
            p.waitFor();
            stuck.cancel(false);
            return new String(out, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private static boolean tryRun(List<String> cmd) {
        try {
            Process p = new ProcessBuilder(cmd).start();
            return p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean tryStart(List<String> cmd) {
        try {
            new ProcessBuilder(cmd).start();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static void loadArtFile(Path file, String key) {
        try {
            BufferedImage img = ImageIO.read(file.toFile());
            if (img != null) showArt(img, key);
        } catch (Exception e) {
            Phone.LOG.warn("Spotify cover: {}", e.toString());
        }
    }

    private static void loadArtUrl(String url, String key) {
        if (key.equals(artKey) || url == null || !url.startsWith("http")) {
            if (url == null || url.isBlank()) hasArt = hasArt && key.equals(artKey);
            return;
        }
        artKey = key;
        try {
            HttpResponse<byte[]> r = HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            if (r.statusCode() / 100 != 2) return;
            BufferedImage img = ImageIO.read(new java.io.ByteArrayInputStream(r.body()));
            if (img != null) showArt(img, key);
        } catch (Exception e) {
            Phone.LOG.warn("Spotify cover: {}", e.toString());
        }
    }

    /** The cover, shrunk to 128 px, onto the phone's texture (on the game thread). */
    private static void showArt(BufferedImage src, String key) {
        int s = 128;
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        var g = img.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        int side = Math.min(src.getWidth(), src.getHeight());   // the middle square (Windows covers can have bars)
        g.drawImage(src, 0, 0, s, s, (src.getWidth() - side) / 2, (src.getHeight() - side) / 2, (src.getWidth() + side) / 2, (src.getHeight() + side) / 2, null);
        g.dispose();
        int[] px = img.getRGB(0, 0, s, s, null, 0, s);
        artKey = key;
        Minecraft.getInstance().execute(() -> {
            if (artTex == null) {
                artTex = Platform.P.dynamic(ART, "p01t3rphone spotify cover", new NativeImage(s, s, false), Platform.Filter.DEFAULT);
            }
            NativeImage n = artTex.getPixels();
            for (int i = 0; i < px.length; i++) n.setPixel(i % s, i / s, px[i] | 0xFF000000);
            artTex.upload();
            hasArt = true;
        });
    }
}
