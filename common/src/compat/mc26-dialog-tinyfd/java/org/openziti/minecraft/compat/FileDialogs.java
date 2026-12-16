package org.openziti.minecraft.compat;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;
import org.openziti.minecraft.ZitiMc;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.function.Consumer;

/** The OS file dialog, Minecraft 26.1 and 26.2: tinyfd, blocking, so it runs on its own thread. */
public final class FileDialogs {

    private FileDialogs() {
    }

    /**
     * Opens the identity file dialog at {@code start}. {@code chosen} gets the file (on the dialog's thread),
     * {@code closed} runs once the dialog is gone, chosen or not.
     */
    public static void openIdentity(String start, Consumer<Path> chosen, Runnable closed) {
        Thread t = new Thread(() -> {
            String file = null;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                PointerBuffer filters = stack.mallocPointer(2);
                filters.put(stack.UTF8("*.json"));
                filters.put(stack.UTF8("*.jwt"));
                filters.flip();
                file = TinyFileDialogs.tinyfd_openFileDialog("Choose OpenZiti Identity File", start, filters,
                    "OpenZiti identity (.json, .jwt)", false);
            } catch (Exception | LinkageError th) {
                ZitiMc.LOG.warn("File dialog failed", th);
            } finally {
                closed.run();
            }
            if (file != null) chosen.accept(Paths.get(file));
        }, "openziti-file-dialog");
        t.setDaemon(true);
        t.start();
    }
}
