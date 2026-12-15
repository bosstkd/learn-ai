package com.learnai.runner;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Noms des conteneurs créés et pas encore supprimés, inscrits AVANT la création : après un arrêt brutal du service,
 * le nettoyage périodique les retrouve sans lister les conteneurs (opération refusée par le proxy). Fichier
 * {@code <journal-dir>/containers.txt} (volume nommé) ; dossier vide = en mémoire seulement.
 */
public class ContainerJournal {
    private final Path file;
    private final Set<String> names = new LinkedHashSet<>();

    public ContainerJournal(String directory) {
        this.file = directory == null || directory.isBlank() ? null : Path.of(directory, "containers.txt");
        if (file != null && Files.exists(file)) {
            try {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    if (line.startsWith(ContainerSpec.NAME_PREFIX)) {
                        names.add(line.trim());
                    }
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    public synchronized void add(String name) {
        names.add(name);
        save();
    }

    public synchronized void remove(String name) {
        if (names.remove(name)) {
            save();
        }
    }

    public synchronized List<String> names() {
        return List.copyOf(names);
    }

    private void save() {
        if (file == null) {
            return;
        }
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("containers.txt.tmp");
            Files.write(tmp, names, StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
