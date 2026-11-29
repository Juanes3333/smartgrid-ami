package co.edu.icesi.smartgrid.analytics.io;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** Resuelve rutas (archivos o directorios, recursivo) a una lista de archivos ordenada por ruta. */
public final class ReadingFiles {

    private ReadingFiles() {
    }

    public static List<Path> resolve(List<Path> roots, String glob) throws IOException {
        PathMatcher matcher = FileSystems.getDefault().getPathMatcher("glob:" + glob);
        List<Path> out = new ArrayList<>();
        for (Path root : roots) {
            if (Files.isDirectory(root)) {
                try (Stream<Path> s = Files.walk(root)) {
                    s.filter(Files::isRegularFile).filter(p -> matcher.matches(p.getFileName())).forEach(out::add);
                }
            } else if (Files.isRegularFile(root)) {
                out.add(root);
            } else {
                throw new IOException("No existe: " + root);
            }
        }
        out.sort(null);
        return out;
    }
}
