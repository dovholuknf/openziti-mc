package org.openziti.minecraft.compat;

import org.lwjgl.sdl.SDLDialog;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.sdl.SDL_DialogFileFilter;
import org.lwjgl.system.MemoryUtil;
import org.openziti.minecraft.ZitiMc;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * The OS file dialog, Minecraft 26.3+: the game runs on SDL and no longer ships tinyfd. SDL's dialog is
 * asynchronous: it is opened from the game thread and calls back, maybe on another thread, when it closes.
 * The native callback and the filters must outlive every dialog still open, so they are made once and never freed;
 * each open gets an id, passed to SDL as userdata, that finds its own handlers when its callback comes.
 */
public final class FileDialogs {

    private record Request(Consumer<Path> chosen, Runnable closed) {}

    private static final Map<Long, Request> REQUESTS = new ConcurrentHashMap<>();
    private static final AtomicLong NEXT_ID = new AtomicLong(1);

    private static SDL_DialogFileCallback callback;
    private static SDL_DialogFileFilter.Buffer filters;

    private FileDialogs() {
    }

    /**
     * Opens the identity file dialog at {@code start}. Call on the game thread. {@code chosen} gets the file,
     * {@code closed} runs once the dialog is gone, chosen or not.
     */
    public static synchronized void openIdentity(String start, Consumer<Path> chosen, Runnable closed) {
        long id = NEXT_ID.getAndIncrement();
        REQUESTS.put(id, new Request(chosen, closed));
        try {
            init();
            SDLDialog.SDL_ShowOpenFileDialog(callback, id, 0L, filters, start, false);
        } catch (Exception | LinkageError th) {
            ZitiMc.LOG.warn("File dialog failed", th);
            Request r = REQUESTS.remove(id);
            if (r != null) r.closed().run();
        }
    }

    private static void init() {
        if (callback != null) return;
        filters = SDL_DialogFileFilter.calloc(1);
        filters.get(0).set(MemoryUtil.memUTF8("OpenZiti identity (.json, .jwt)"), MemoryUtil.memUTF8("json;jwt"));
        callback = SDL_DialogFileCallback.create(FileDialogs::done);
    }

    private static void done(long userdata, long filelist, int filter) {
        Request r = REQUESTS.remove(userdata);
        if (r == null) return;
        String file = null;
        try {
            if (filelist == 0) {
                ZitiMc.LOG.warn("File dialog failed");
            } else {
                long first = MemoryUtil.memGetAddress(filelist);
                if (first != 0) file = MemoryUtil.memUTF8(first);
            }
        } catch (Exception | LinkageError th) {
            ZitiMc.LOG.warn("File dialog failed", th);
        } finally {
            r.closed().run();
        }
        if (file != null) r.chosen().accept(Paths.get(file));
    }
}
