package com.leatherclient.mod.gui;

import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.io.File;

/**
 * Runs in its own JVM (spawned by VanillaScreenTheme) because Minecraft sets
 * java.awt.headless=true, which makes Swing throw HeadlessException inside the game process.
 * Prints the chosen absolute path on stdout, or nothing if cancelled.
 */
public final class BackgroundPicker {
    private BackgroundPicker() {}

    public static void main(String[] args) {
        final String current = args.length > 0 ? args[0] : "";
        try {
            SwingUtilities.invokeAndWait(() -> {
                JFrame owner = new JFrame("Choose background image");
                owner.setUndecorated(true);
                owner.setAlwaysOnTop(true);
                owner.setSize(1, 1);
                owner.setLocationRelativeTo(null);
                owner.setVisible(true);
                try {
                    JFileChooser chooser = new JFileChooser();
                    chooser.setDialogTitle("Choose background image");
                    chooser.setAcceptAllFileFilterUsed(true);
                    chooser.setFileFilter(new FileNameExtensionFilter(
                            "Images (PNG, JPG, BMP, WebP)", "png", "jpg", "jpeg", "bmp", "webp"));
                    if (current != null && !current.isEmpty()) {
                        File f = new File(current);
                        if (f.isFile()) {
                            chooser.setCurrentDirectory(f.getParentFile());
                            chooser.setSelectedFile(f);
                        }
                    }
                    owner.toFront();
                    owner.requestFocus();
                    if (chooser.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION) {
                        File selected = chooser.getSelectedFile();
                        if (selected != null) {
                            System.out.println(selected.getAbsolutePath());
                            System.out.flush();
                        }
                    }
                } finally {
                    owner.dispose();
                }
            });
        } catch (Throwable t) {
            System.err.println("[LeatherBackgroundPicker] " + t);
        }
        System.exit(0);
    }
}
