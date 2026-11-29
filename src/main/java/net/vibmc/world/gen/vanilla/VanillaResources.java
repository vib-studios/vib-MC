package net.vibmc.world.gen.vanilla;

import java.io.IOException;
import java.net.JarURLConnection;
import java.net.URL;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.stream.Stream;

/** Enumerates vendored vanilla datapack resources from the runtime classpath. */
public final class VanillaResources {
    public static final String DATA_ROOT = "vanilla/data/minecraft/";

    public static final class Resource {
        public final URL url;
        public final String name;
        public final String id;

        Resource(URL url, String name, String suffix) {
            this.url = url;
            this.name = name.replace('\\', '/');
            this.id = "minecraft:" + this.name.substring(0, this.name.length() - suffix.length());
        }

        @Override
        public String toString() {
            return name + " -> " + url.toExternalForm();
        }
    }

    private VanillaResources() {}

    /** Lists classpath resources under {@code directory}, with ids relative to that directory. */
    public static List<Resource> list(String directory, String suffix) {
        List<Resource> result = new ArrayList<Resource>();
        ClassLoader loader = classLoader();
        if (loader == null) return result;

        Enumeration<URL> roots;
        try {
            roots = loader.getResources(directory);
        } catch (IOException ignored) {
            return result;
        }

        while (roots.hasMoreElements()) {
            URL root = roots.nextElement();
            try {
                if ("file".equals(root.getProtocol())) {
                    addDirectory(Paths.get(root.toURI()), suffix, result);
                } else if ("jar".equals(root.getProtocol())) {
                    addJar(root, suffix, result);
                }
            } catch (Exception ignored) {
                // A broken classpath entry must never stop server startup.
            }
        }

        Collections.sort(result, new Comparator<Resource>() {
            @Override
            public int compare(Resource left, Resource right) {
                return left.name.compareTo(right.name);
            }
        });
        return result;
    }

    private static void addDirectory(Path directory, String suffix, List<Resource> target) throws IOException {
        if (!Files.isDirectory(directory)) return;
        try (Stream<Path> stream = Files.walk(directory)) {
            for (Path path : (Iterable<Path>) stream.filter(Files::isRegularFile)::iterator) {
                String name = directory.relativize(path).toString();
                if (!name.endsWith(suffix)) continue;
                target.add(new Resource(path.toUri().toURL(), name, suffix));
            }
        }
    }

    private static void addJar(URL root, String suffix, List<Resource> target) throws IOException {
        JarURLConnection connection = (JarURLConnection) root.openConnection();
        JarFile jar = connection.getJarFile();
        String prefix = connection.getEntryName();
        if (prefix == null) return;
        if (!prefix.endsWith("/")) prefix += "/";
        URL jarFile = connection.getJarFileURL();

        Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            String name = entry.getName();
            if (entry.isDirectory() || !name.startsWith(prefix) || !name.endsWith(suffix)) continue;
            String relative = name.substring(prefix.length());
            URL resource = new URL("jar:" + jarFile.toExternalForm() + "!/" + name);
            target.add(new Resource(resource, relative, suffix));
        }
    }

    private static ClassLoader classLoader() {
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        return context != null ? context : VanillaResources.class.getClassLoader();
    }
}
