package dev.valkdz.glassify.dev;

import dev.valkdz.glassify.Glassify;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.ClassDefinition;
import java.lang.instrument.Instrumentation;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Stream;

/**
 * TEMPORARY development helper: applies code and resource changes to the running game without a restart.
 * <p>
 * Only active in {@code runClient} (the {@code glassify.dev} property, set in build.gradle). A watcher looks at the
 * compiled classes and resources of the project; after {@code gradlew classes} it
 * <ul>
 *   <li>redefines every changed class that is already loaded (new method bodies and constants take effect at once;
 *       new or removed methods and fields still need a restart, and the log says so), and</li>
 *   <li>reloads the resource packs when resources changed (lang files, shaders, textures).</li>
 * </ul>
 * The Instrumentation comes from attaching a tiny agent ({@link HotSwapAgent}) to this very JVM.
 * Every result goes to {@code glassify-hotswap.log} in the game directory and to the game log.
 * Remove this package (and its lines in MainClient and build.gradle) when it's no longer needed.
 */
public final class HotSwap {
    private static final String CLASSES_PROPERTY = "glassify.dev.classes";
    private static final String RESOURCES_PROPERTY = "glassify.dev.resources";
    private static final long POLL_MS = 300;
    /** Mixins are merged into Minecraft's classes and the agent lives in another class loader: never redefined. */
    private static final String SKIPPED_PACKAGE = "dev.valkdz.glassify.mixin.";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private static Path logFile;

    private HotSwap() {
    }

    public static void start() {
        if (!Boolean.getBoolean("glassify.dev")) {
            return;
        }
        String classes = System.getProperty(CLASSES_PROPERTY);
        String resources = System.getProperty(RESOURCES_PROPERTY);
        if (classes == null) {
            return;
        }
        logFile = Path.of("glassify-hotswap.log").toAbsolutePath();
        Instrumentation instrumentation;
        try {
            instrumentation = instrumentation();
        } catch (Exception e) {
            log("Hot swap unavailable: " + e);
            Glassify.LOGGER.warn("[HotSwap] could not attach the agent", e);
            return;
        }
        Thread thread = new Thread(() -> watch(instrumentation, Path.of(classes),
                resources != null ? Path.of(resources) : null), "Glassify-HotSwap");
        thread.setDaemon(true);
        thread.start();
        log("Hot swap ready, watching " + classes);
    }

    private static Instrumentation instrumentation() throws Exception {
        Object existing = System.getProperties().get(HotSwapAgent.PROPERTY);
        if (existing instanceof Instrumentation instrumentation) {
            return instrumentation;
        }
        Path jar = agentJar();
        // Reflection, so the mod doesn't need the jdk.attach module to load when this is off.
        Class<?> vmClass = Class.forName("com.sun.tools.attach.VirtualMachine");
        Object vm = vmClass.getMethod("attach", String.class).invoke(null, String.valueOf(ProcessHandle.current().pid()));
        try {
            vmClass.getMethod("loadAgent", String.class).invoke(vm, jar.toString());
        } finally {
            vmClass.getMethod("detach").invoke(vm);
        }
        Object loaded = System.getProperties().get(HotSwapAgent.PROPERTY);
        if (!(loaded instanceof Instrumentation instrumentation)) {
            throw new IllegalStateException("the agent did not report back");
        }
        return instrumentation;
    }

    /** A jar with just the agent class and the manifest that makes it an agent allowed to redefine classes. */
    private static Path agentJar() throws IOException {
        String entry = HotSwapAgent.class.getName().replace('.', '/') + ".class";
        byte[] bytes;
        try (InputStream in = HotSwap.class.getResourceAsStream("/" + entry)) {
            if (in == null) {
                throw new IOException("agent class not found");
            }
            bytes = in.readAllBytes();
        }
        Manifest manifest = new Manifest();
        Attributes attributes = manifest.getMainAttributes();
        attributes.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        attributes.putValue("Agent-Class", HotSwapAgent.class.getName());
        attributes.putValue("Can-Redefine-Classes", "true");
        attributes.putValue("Can-Retransform-Classes", "true");
        Path jar = Files.createTempFile("glassify-hotswap", ".jar");
        jar.toFile().deleteOnExit();
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
            out.putNextEntry(new JarEntry(entry));
            out.write(bytes);
            out.closeEntry();
        }
        return jar;
    }

    private static void watch(Instrumentation instrumentation, Path classes, Path resources) {
        Map<Path, Long> classTimes = snapshot(classes, ".class");
        Map<Path, Long> resourceTimes = resources != null ? snapshot(resources, "") : Map.of();
        while (true) {
            try {
                Thread.sleep(POLL_MS);
                Map<Path, Long> nowClasses = snapshot(classes, ".class");
                List<Path> changed = changed(classTimes, nowClasses);
                if (!changed.isEmpty()) {
                    // javac writes the files one by one: wait until a poll sees nothing new.
                    Thread.sleep(POLL_MS);
                    nowClasses = snapshot(classes, ".class");
                    changed = changed(classTimes, nowClasses);
                    classTimes = nowClasses;
                    redefine(instrumentation, classes, changed);
                }
                if (resources != null) {
                    Map<Path, Long> nowResources = snapshot(resources, "");
                    if (!changed(resourceTimes, nowResources).isEmpty()) {
                        Thread.sleep(POLL_MS);
                        resourceTimes = snapshot(resources, "");
                        log("Resources changed: reloading resource packs");
                        Minecraft minecraft = Minecraft.getInstance();
                        minecraft.execute(minecraft::reloadResourcePacks);
                    }
                }
            } catch (InterruptedException e) {
                return;
            } catch (Exception e) {
                log("Watcher error: " + e);
            }
        }
    }

    private static Map<Path, Long> snapshot(Path root, String suffix) {
        Map<Path, Long> times = new HashMap<>();
        if (!Files.isDirectory(root)) {
            return times;
        }
        try (Stream<Path> files = Files.walk(root)) {
            files.filter(Files::isRegularFile).filter(file -> file.toString().endsWith(suffix)).forEach(file -> {
                try {
                    times.put(file, Files.getLastModifiedTime(file).toMillis());
                } catch (IOException ignored) {
                    // Being rewritten right now: the next poll sees it.
                }
            });
        } catch (IOException | RuntimeException ignored) {
            // The build is replacing the directory: the next poll sees it.
        }
        return times;
    }

    private static List<Path> changed(Map<Path, Long> before, Map<Path, Long> now) {
        List<Path> changed = new ArrayList<>();
        now.forEach((file, time) -> {
            if (!time.equals(before.get(file))) {
                changed.add(file);
            }
        });
        return changed;
    }

    private static void redefine(Instrumentation instrumentation, Path root, List<Path> files) {
        Map<String, Path> byName = new HashMap<>();
        for (Path file : files) {
            String name = root.relativize(file).toString().replace('\\', '/').replace('/', '.');
            name = name.substring(0, name.length() - ".class".length());
            if (!name.startsWith(SKIPPED_PACKAGE) && !name.equals(HotSwapAgent.class.getName())) {
                byName.put(name, file);
            }
        }
        // Only classes already loaded by the mod's class loader; the others load the new code when first used.
        ClassLoader modLoader = HotSwap.class.getClassLoader();
        List<ClassDefinition> definitions = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (Class<?> loaded : instrumentation.getAllLoadedClasses()) {
            Path file = byName.get(loaded.getName());
            if (file != null && loaded.getClassLoader() == modLoader) {
                try {
                    definitions.add(new ClassDefinition(loaded, Files.readAllBytes(file)));
                    names.add(simpleName(loaded.getName()));
                } catch (IOException e) {
                    log("Could not read " + file + ": " + e);
                }
            }
        }
        if (definitions.isEmpty()) {
            log("Compiled " + byName.size() + " class(es), none loaded yet: nothing to swap");
            return;
        }
        try {
            instrumentation.redefineClasses(definitions.toArray(ClassDefinition[]::new));
            log("Swapped " + names.size() + " class(es): " + String.join(", ", names));
        } catch (Throwable all) {
            // One at a time, to say which ones need a restart.
            List<String> swapped = new ArrayList<>();
            List<String> failed = new ArrayList<>();
            for (int i = 0; i < definitions.size(); i++) {
                try {
                    instrumentation.redefineClasses(definitions.get(i));
                    swapped.add(names.get(i));
                } catch (Throwable e) {
                    failed.add(names.get(i) + " (" + e.getClass().getSimpleName()
                            + (e.getMessage() != null ? ": " + e.getMessage() : "") + ")");
                }
            }
            if (!swapped.isEmpty()) {
                log("Swapped " + swapped.size() + " class(es): " + String.join(", ", swapped));
            }
            log("RESTART NEEDED for " + String.join("; ", failed));
        }
    }

    private static String simpleName(String name) {
        return name.substring(name.lastIndexOf('.') + 1);
    }

    private static synchronized void log(String message) {
        Glassify.LOGGER.info("[HotSwap] {}", message);
        if (logFile == null) {
            return;
        }
        try {
            Files.writeString(logFile, LocalTime.now().format(TIME) + " " + message + System.lineSeparator(),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {
        }
    }
}
