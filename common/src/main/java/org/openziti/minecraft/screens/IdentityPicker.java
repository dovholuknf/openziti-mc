package org.openziti.minecraft.screens;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;
import org.openziti.minecraft.compat.Gfx;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.identity.IdentityFiles;
import org.openziti.minecraft.identity.JwtEnrollment;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * The Identity File row: a button that names the chosen file and opens the OS file dialog, a
 * line under it (the drop hint, enrolling, or what went wrong), and a dropped file. A
 * {@code .jwt} is enrolled in the background and replaced by the {@code .json} it makes.
 */
public final class IdentityPicker {

    public static final int GRAY = Ui.LABEL;
    public static final int WHITE = Ui.WHITE;
    public static final int RED = Ui.RED;
    public static final int YELLOW = Ui.YELLOW;
    public static final int GREEN = Ui.GREEN;

    private static volatile boolean dialogOpen;

    private final Runnable onChange;
    private volatile String path;
    private volatile String busy;
    private volatile String error;
    /** {@link #error} is the file-is-not-an-identity case, which the status line words shorter. */
    private volatile boolean notAnIdentity;
    private volatile boolean checking;
    /**
     * Counts picks, on the client thread. A check or enrollment applies its result only if no
     * newer pick came while it ran.
     */
    private int selection;

    public IdentityPicker(String initial, Runnable onChange) {
        this.path = initial == null ? "" : initial;
        this.onChange = onChange;
        Path p = this.path.isBlank() ? null : Paths.get(this.path);
        if (p != null && !JwtEnrollment.isJwt(p) && Files.isRegularFile(p)) check(p);
    }

    /** Reads and checks {@code file} on its own thread, so a big or slow file does not stop the game. */
    private void check(Path file) {
        checking = true;
        int pick = selection;
        Minecraft mc = Minecraft.getInstance();
        Thread t = new Thread(() -> {
            IdentityFiles.Checked checked;
            try {
                checked = IdentityFiles.check(file);
            } catch (Exception th) {
                ZitiMc.LOG.debug("Checking the identity file failed ({})", th.getClass().getName());
                checked = IdentityFiles.Checked.notIdentity();
            }
            IdentityFiles.Checked found = checked;
            mc.execute(() -> {
                if (pick != selection) return;
                checking = false;
                error = found.problem();
                notAnIdentity = found.notAnIdentity();
                onChange.run();
            });
        }, "openziti-identity-check");
        t.setDaemon(true);
        t.start();
    }

    public String path() {
        return path;
    }

    /** True when the chosen file is an identity this mod can load. */
    public boolean ready() {
        if (busy != null || checking || error != null || path.isBlank()) return false;
        Path p = Paths.get(path);
        return Files.isRegularFile(p) && !JwtEnrollment.isJwt(p);
    }

    /** Opens the OS file dialog on its own thread, so the game keeps drawing. */
    public void choose() {
        if (dialogOpen) return;
        dialogOpen = true;
        Minecraft mc = Minecraft.getInstance();
        String start = startFolder();
        Thread t = new Thread(() -> {
            String chosen = null;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                PointerBuffer filters = stack.mallocPointer(2);
                filters.put(stack.UTF8("*.json"));
                filters.put(stack.UTF8("*.jwt"));
                filters.flip();
                chosen = TinyFileDialogs.tinyfd_openFileDialog("Choose OpenZiti Identity File", start, filters,
                    "OpenZiti identity (.json, .jwt)", false);
            } catch (Exception | LinkageError th) {
                ZitiMc.LOG.warn("File dialog failed", th);
            } finally {
                dialogOpen = false;
            }
            if (chosen != null) {
                Path p = Paths.get(chosen);
                mc.execute(() -> accept(p));
            }
        }, "openziti-file-dialog");
        t.setDaemon(true);
        t.start();
    }

    /** Uses {@code file}: a {@code .json} at once, a {@code .jwt} after enrolling it. */
    public void accept(Path file) {
        int pick = ++selection;
        error = null;
        notAnIdentity = false;
        checking = false;
        if (!JwtEnrollment.isJwt(file)) {
            path = file.toAbsolutePath().toString();
            // Checked now, so a wrong file is refused here and not when joining or hosting.
            if (Files.isRegularFile(file)) check(file);
            busy = null;
            onChange.run();
            return;
        }
        busy = "Enrolling " + file.getFileName() + "...";
        onChange.run();
        Minecraft mc = Minecraft.getInstance();
        Thread t = new Thread(() -> {
            String done = null;
            String failed = null;
            try {
                done = ZitiMc.useIdentityFile(file).toAbsolutePath().toString();
            } catch (Exception th) {
                // The mod words its own failures; anything else could quote the token.
                failed = th instanceof java.io.IOException && th.getMessage() != null
                    ? th.getMessage() : "Could not enroll " + file.getFileName() + ".";
            }
            String ok = done;
            String err = failed;
            mc.execute(() -> {
                if (pick != selection) return;
                busy = null;
                if (ok != null) path = ok;
                error = err;
                notAnIdentity = false;
                onChange.run();
            });
        }, "openziti-enroll");
        t.setDaemon(true);
        t.start();
    }

    /** Takes the first dropped file. */
    public void drop(List<Path> paths) {
        if (paths != null && !paths.isEmpty()) accept(paths.get(0));
    }

    /** The text of the Choose button: the file's name, or what to do. */
    public Component buttonLabel(Font font, int width) {
        if (busy != null) return Ui.colored(Ui.fit(font, busy, width), YELLOW);
        if (path.isBlank()) return Component.literal("Choose Identity File...");
        Path p = Paths.get(path).toAbsolutePath();
        String name = p.getFileName().toString();
        if (!Files.isRegularFile(p)) return Ui.colored(Ui.fit(font, name, width - font.width(" (not found)"))
            + " (not found)", RED);
        return Component.literal(Ui.fit(font, name, width));
    }

    /** The line under the button: what went wrong, else the drop hint. */
    public Component statusLine(Font font, int width) {
        if (notAnIdentity && error != null) {
            // One line: the whole sentence is in the button's tooltip.
            return Ui.colored(Ui.fit(font, "Not an enrolled identity. Choose another file", width), RED);
        }
        if (error != null) return Ui.colored(Ui.fit(font, error, width), RED);
        return Ui.colored(Ui.fit(font, "Click, or drop a .json or .jwt file here", width), Ui.HINT);
    }

    /** The button's tooltip: the whole path and the whole error. */
    public Component tooltip() {
        StringBuilder b = new StringBuilder();
        if (!path.isBlank()) b.append(Paths.get(path).toAbsolutePath());
        else b.append("No identity file chosen yet.");
        if (error != null) b.append("\n\n").append(error);
        b.append("\n\nAn enrollment token (.jwt) is enrolled once and replaced by the identity (.json) it makes.");
        return Component.literal(b.toString());
    }

    /** The full error, for a tooltip when two lines are not enough. */
    public String error() {
        return error;
    }

    private String startFolder() {
        Path p = path.isBlank() ? IdentityFiles.dir().toAbsolutePath() : Paths.get(path).toAbsolutePath().getParent();
        if (p == null || !Files.isDirectory(p)) p = Paths.get("").toAbsolutePath();
        return p.toString() + File.separator;
    }
}
