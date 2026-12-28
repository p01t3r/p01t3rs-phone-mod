package dev.p01t3rphone;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.SDLDialog;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.sdl.SDL_DialogFileFilter;
import org.lwjgl.system.MemoryUtil;

/** The computer's own "open a file" window (through the game window's SDL), for importing into apps. */
final class FilePicker {
    private static SDL_DialogFileCallback pending;
    private static SDL_DialogFileFilter.Buffer filters;
    private static ByteBuffer name, pattern;

    private FilePicker() {
    }

    /** {@code patterns}: extensions without dots, split by ';' (like "md;txt"). {@code done} gets the file, on the game's thread; nothing if cancelled. */
    static void open(String label, String patterns, Consumer<Path> done) {
        if (pending != null) return;   // one at a time
        try {
            name = MemoryUtil.memUTF8(label);
            pattern = MemoryUtil.memUTF8(patterns);
            filters = SDL_DialogFileFilter.malloc(1);
            filters.get(0).name(name).pattern(pattern);
            pending = SDL_DialogFileCallback.create((userdata, list, filter) -> {
                Path chosen = null;
                try {
                    if (list != 0L) {
                        long first = MemoryUtil.memGetAddress(list);
                        if (first != 0L) chosen = Path.of(MemoryUtil.memUTF8(first));
                    }
                } catch (Throwable t) {
                    Phone.LOG.warn("File picker: {}", t.toString());
                }
                Path file = chosen;
                Minecraft.getInstance().execute(() -> {   // after SDL has finished with the callback and filters
                    free();
                    if (file != null) done.accept(file);
                });
            });
            SDLDialog.SDL_ShowOpenFileDialog(pending, 0L, Minecraft.getInstance().getWindow().handle(), filters, (CharSequence) null, false);
        } catch (Throwable t) {
            Phone.LOG.warn("Couldn't open the file picker: {}", t.toString());
            free();
            PhoneUI.toast("Couldn't open files");
        }
    }

    private static void free() {
        if (pending != null) pending.free();
        if (filters != null) filters.free();
        if (name != null) MemoryUtil.memFree(name);
        if (pattern != null) MemoryUtil.memFree(pattern);
        pending = null;
        filters = null;
        name = pattern = null;
    }
}
