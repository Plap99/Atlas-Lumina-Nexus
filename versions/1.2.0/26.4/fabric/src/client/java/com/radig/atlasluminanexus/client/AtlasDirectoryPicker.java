package com.radig.atlasluminanexus.client;

import net.minecraft.client.Minecraft;

import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.nio.file.Path;
import java.util.function.Consumer;

/** Opens the OS picker without blocking the game thread. */
public final class AtlasDirectoryPicker {
    private AtlasDirectoryPicker() { }

    public static void pick(Minecraft client, boolean directory, Path initial, Consumer<Path> callback) {
        SwingUtilities.invokeLater(() -> {
            Path selected = null;
            JFrame owner = null;
            try {
                owner = new JFrame();
                owner.setUndecorated(true);
                owner.setSize(1, 1);
                owner.setLocationRelativeTo(null);
                owner.setAlwaysOnTop(true);
                owner.setVisible(true);
                owner.toFront();
                JFileChooser chooser = new JFileChooser(initial == null ? null : initial.toFile());
                chooser.setDialogTitle(directory ? "Seleccionar perfil de CurseForge" : "Seleccionar respaldo ZIP de Atlas");
                chooser.setFileSelectionMode(directory ? JFileChooser.DIRECTORIES_ONLY : JFileChooser.FILES_ONLY);
                chooser.setMultiSelectionEnabled(false);
                if (!directory) {
                    chooser.setAcceptAllFileFilterUsed(false);
                    chooser.setFileFilter(new FileNameExtensionFilter("Respaldo Atlas (*.zip)", "zip"));
                }
                if (chooser.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION)
                    selected = chooser.getSelectedFile().toPath();
            } catch (Exception exception) {
                System.err.println("[ALN] No se pudo abrir el selector de archivos: " + exception);
            } finally {
                if (owner != null) owner.dispose();
            }
            Path result = selected;
            client.execute(() -> callback.accept(result));
        });
    }
}
