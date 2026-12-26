package dev.p01t3rphone;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.util.Util;

/** Spaces out history requests to Essential so scrolling or a long chat list can't flood it. */
final class History {
    private static final Set<Long> askedRecent = new HashSet<>();
    private static final ArrayDeque<Long> queue = new ArrayDeque<>();
    private static final Map<Long, Long> olderAskedAt = new HashMap<>();
    private static final Map<Long, Long> olderBefore = new HashMap<>();
    private static final Map<Long, Integer> olderTries = new HashMap<>();
    private static long nextSend;

    private History() {
    }

    /** Ask once per session for a chat's latest messages (for its preview line). */
    static void wantRecent(long channelId) {
        if (askedRecent.add(channelId)) queue.add(channelId);
    }

    /** Ask for messages older than {@code oldestId}; ignored while the same request is still fresh. */
    static void wantOlder(long channelId, long oldestId) {
        long now = Util.getMillis();
        Long before = olderBefore.get(channelId);
        Long at = olderAskedAt.get(channelId);
        boolean same = before != null && before == oldestId;
        if (same && olderTries.getOrDefault(channelId, 0) >= 2) return;   // asked twice, nothing older came: start of the chat
        if (same && at != null && now - at < 4000) return;               // still waiting for the answer
        if (at != null && now - at < 1000) return;
        olderTries.put(channelId, same ? olderTries.getOrDefault(channelId, 0) + 1 : 1);
        olderBefore.put(channelId, oldestId);
        olderAskedAt.put(channelId, now);
        EssentialBridge.requestOlder(channelId, oldestId);
    }

    static void tick() {
        long now = Util.getMillis();
        if (queue.isEmpty() || now < nextSend) return;
        nextSend = now + 400;
        EssentialBridge.requestRecent(queue.poll());
    }

    static void clear() {
        askedRecent.clear();
        queue.clear();
        olderAskedAt.clear();
        olderBefore.clear();
        olderTries.clear();
    }
}
