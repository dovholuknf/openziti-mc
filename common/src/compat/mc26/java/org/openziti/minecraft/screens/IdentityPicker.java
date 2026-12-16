package org.openziti.minecraft.screens;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.compat.FileDialogs;
import org.openziti.minecraft.identity.IdentityFiles;
import org.openziti.minecraft.identity.JwtEnrollment;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * The Identity File rows: shows the chosen file as folder (gray) and name (white), opens the
 * OS file dialog, and takes a dropped file. A {@code .jwt} is enrolled in the background and
 * replaced by the {@code .json} it makes. Minecraft 26.x copy: drawn on a {@code GuiGraphicsExtractor}.
 */
public final class IdentityPicker {

    // ARGB: 26.x skips text whose alpha is 0.

    public static final int GRAY = 0xFFA0A0A0;
    public static final int WHITE = 0xFFFFFFFF;
    public static final int RED = 0xFFFF5555;
    public static final int YELLOW = 0xFFFFFF55;
    public static final int GREEN = 0xFF55FF55;

    private static volatile boolean dialogOpen;

    private final Runnable onChange;
    private volatile String path;
    private volatile String busy;
    private volatile String error;
    /** Counts choices; an enrollment that finishes after a newer choice is dropped. Render thread only. */
    private int pick;

    public IdentityPicker(String initial, Runnable onChange) {
        this.path = initial == null ? "" : initial;
        this.onChange = onChange;
    }

    public String path() {
        return path;
    }

    /** True when the chosen file is an identity this mod can load. */
    public boolean ready() {
        if (busy != null || error != null || path.isBlank()) return false;
        Path p = Paths.get(path);
        return Files.isRegularFile(p) && !JwtEnrollment.isJwt(p);
    }

    /** Opens the OS file dialog; the game keeps drawing while it is up. */
    public void choose() {
        if (dialogOpen) return;
        dialogOpen = true;
        Minecraft mc = Minecraft.getInstance();
        FileDialogs.openIdentity(startFolder(), p -> mc.execute(() -> accept(p)), () -> dialogOpen = false);
    }

    /** Uses {@code file}: a {@code .json} at once, a {@code .jwt} after enrolling it. */
    public void accept(Path file) {
        int mine = ++pick;
        error = null;
        if (!JwtEnrollment.isJwt(file)) {
            path = file.toAbsolutePath().toString();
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
            } catch (Exception | LinkageError th) {
                // The mod words its own failures; anything else could quote the token.
                failed = th instanceof java.io.IOException && th.getMessage() != null
                    ? th.getMessage() : "Could not enroll " + file.getFileName() + ".";
            }
            String ok = done;
            String err = failed;
            mc.execute(() -> {
                if (mine != pick) return;
                busy = null;
                if (ok != null) path = ok;
                error = err;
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

    /** Draws the two lines under the "Identity File" label. */
    public void render(GuiGraphicsExtractor g, Font font, int x, int y, int width) {
        if (busy != null) {
            g.text(font, busy, x, y, YELLOW);
            return;
        }
        if (error != null) {
            List<FormattedCharSequence> lines = font.split(Component.literal(error), width);
            for (int i = 0; i < Math.min(2, lines.size()); i++) {
                g.text(font, lines.get(i), x, y + i * 11, RED);
            }
            return;
        }
        if (path.isBlank()) {
            g.text(font, "No file chosen yet", x, y, GRAY);
            return;
        }
        Path p = Paths.get(path).toAbsolutePath();
        String folder = p.getParent() == null ? "" : p.getParent().toString() + File.separator;
        g.text(font, cutLeft(font, folder, width), x, y, GRAY);
        String name = p.getFileName().toString();
        boolean found = Files.isRegularFile(p);
        g.text(font, cutRight(font, found ? name : name + " (not found)", width), x, y + 11,
            found ? WHITE : RED);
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

    /** Long folders lose their start: {@code ...\.minecraft\config\openziti\}. */
    static String cutLeft(Font font, String s, int width) {
        if (font.width(s) <= width) return s;
        String dots = "...";
        int keep = s.length();
        while (keep > 0 && font.width(dots + s.substring(s.length() - keep)) > width) keep--;
        return dots + s.substring(s.length() - keep);
    }

    static String cutRight(Font font, String s, int width) {
        if (font.width(s) <= width) return s;
        return font.plainSubstrByWidth(s, width - font.width("...")) + "...";
    }
}
