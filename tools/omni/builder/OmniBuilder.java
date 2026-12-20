import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;

public final class OmniBuilder {
    private static final String NEO = "org/admany/lc2h/neoforge/";
    private static final String MOD_DESC = "Lnet/neoforged/fml/common/Mod;";
    private static final String SUB_DESC = "Lnet/neoforged/fml/common/EventBusSubscriber;";

    private final Map<String, byte[]> out = new LinkedHashMap<>();

    public static void main(String[] args) throws Exception {
        Path outJar = Paths.get(args[0]);
        Path forgeJar = Paths.get(args[1]);
        Path runtimeDir = Paths.get(args[2]);
        String mcLower = args[3];
        OmniBuilder builder = new OmniBuilder();
        builder.addForge(forgeJar);
        Map<String, Path> modules = new LinkedHashMap<>();
        for (int i = 4; i < args.length; i++) {
            String[] parts = args[i].split("=", 2);
            modules.put(parts[0], Paths.get(parts[1]));
        }
        List<String> configs = new ArrayList<>();
        String baseToml = null;
        for (Map.Entry<String, Path> entry : modules.entrySet()) {
            String toml = builder.addModule(entry.getKey(), entry.getValue(), configs);
            if (baseToml == null) {
                baseToml = toml;
            }
        }
        builder.addRuntime(runtimeDir);
        builder.out.put("META-INF/neoforge.mods.toml", mergeToml(baseToml, mcLower, configs).getBytes(StandardCharsets.UTF_8));
        Files.createDirectories(outJar.getParent());
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(outJar))) {
            for (Map.Entry<String, byte[]> e : builder.out.entrySet()) {
                JarEntry je = new JarEntry(e.getKey());
                je.setTime(0L);
                jos.putNextEntry(je);
                jos.write(e.getValue());
                jos.closeEntry();
            }
        }
        System.out.println("omni entries=" + builder.out.size());
    }

    private static String mergeToml(String base, String mcLower, List<String> configs) {
        String text = base.replace("\r\n", "\n");
        int mixins = text.indexOf("[[mixins]]");
        if (mixins >= 0) {
            text = text.substring(0, mixins);
        }
        text = replaceRange(text, "modId=\"minecraft\"", "[" + mcLower + ",)");
        text = replaceRange(text, "modId=\"neoforge\"", "[21.1,)");
        StringBuilder sb = new StringBuilder(text.stripTrailing()).append("\n");
        for (String cfg : configs) {
            sb.append("\n[[mixins]]\n    config=\"").append(cfg).append("\"\n");
        }
        return sb.toString();
    }

    private static String replaceRange(String text, String marker, String range) {
        int at = text.indexOf(marker);
        if (at < 0) {
            return text;
        }
        int vr = text.indexOf("versionRange=", at);
        int end = text.indexOf('\n', vr);
        return text.substring(0, vr) + "versionRange=\"" + range + "\"" + text.substring(end);
    }

    private void addForge(Path jar) throws IOException {
        try (JarFile jf = new JarFile(jar.toFile())) {
            for (Iterator<JarEntry> it = jf.entries().asIterator(); it.hasNext(); ) {
                JarEntry e = it.next();
                if (e.isDirectory() || e.getName().equals("META-INF/MANIFEST.MF")) {
                    continue;
                }
                out.putIfAbsent(e.getName(), read(jf, e));
            }
        }
    }

    private String addModule(String tag, Path jar, List<String> configs) throws IOException {
        StringBuilder subscribers = new StringBuilder();
        String toml = null;
        try (JarFile jf = new JarFile(jar.toFile())) {
            for (Iterator<JarEntry> it = jf.entries().asIterator(); it.hasNext(); ) {
                JarEntry e = it.next();
                String name = e.getName();
                if (e.isDirectory() || name.equals("META-INF/MANIFEST.MF")) {
                    continue;
                }
                byte[] data = read(jf, e);
                if (name.equals("META-INF/neoforge.mods.toml")) {
                    toml = new String(data, StandardCharsets.UTF_8);
                    continue;
                }
                if (name.equals("mixins.lc2h.neoforge.json")) {
                    putConfig(tag, "main", "GateMain", data, configs);
                    continue;
                }
                if (name.equals("mixins.lc2h.lostcities.neoforge.json")) {
                    putConfig(tag, "lostcities", "GateLostCities", data, configs);
                    continue;
                }
                if (name.equals("mixins.lc2h.chunkdriver.neoforge.json")) {
                    putConfig(tag, "chunkdriver", "GateChunkDriver", data, configs);
                    continue;
                }
                if (name.equals("mixins.lc2h.lostcities.json") || name.equals("mixins.lc2h.chunkdriver.json")) {
                    continue;
                }
                if (name.startsWith(NEO) && name.endsWith(".class")) {
                    byte[] relocated = relocate(tag, data, subscribers);
                    out.put(NEO + tag + "/" + name.substring(NEO.length()), relocated);
                    continue;
                }
                if (name.startsWith("org/admany/lc2h/") && name.endsWith(".class")) {
                    continue;
                }
                if (name.startsWith("META-INF/services/") || name.startsWith("META-INF/jarjar/")) {
                    throw new IOException("unexpected " + name + " in " + jar);
                }
                out.putIfAbsent(name, data);
            }
        }
        out.put("META-INF/lc2h/" + tag + ".subscribers", subscribers.toString().getBytes(StandardCharsets.UTF_8));
        return toml;
    }

    private void putConfig(String tag, String kind, String gate, byte[] data, List<String> configs) {
        String text = new String(data, StandardCharsets.UTF_8);
        text = text.replace("org.admany.lc2h.neoforge.", "org.admany.lc2h.neoforge." + tag + ".");
        text = text.replaceAll("\"plugin\"\\s*:\\s*\"[^\"]*\"", "\"plugin\": \"org.admany.lc2h.omni." + gate + "\"");
        String name = "mixins.lc2h." + tag + "." + kind + ".json";
        out.put(name, text.getBytes(StandardCharsets.UTF_8));
        configs.add(name);
    }

    private byte[] relocate(String tag, byte[] data, StringBuilder subscribers) {
        ClassNode node = new ClassNode();
        new ClassReader(data).accept(node, 0);
        removeAnnotation(node, MOD_DESC);
        AnnotationNode sub = removeAnnotation(node, SUB_DESC);
        String mapped = NEO + tag + "/" + node.name.substring(NEO.length());
        if (sub != null) {
            String bus = "AUTO";
            String dists = "CLIENT,DEDICATED_SERVER";
            if (sub.values != null) {
                for (int i = 0; i + 1 < sub.values.size(); i += 2) {
                    String key = (String) sub.values.get(i);
                    Object value = sub.values.get(i + 1);
                    if (key.equals("bus") && value instanceof String[]) {
                        bus = ((String[]) value)[1];
                    } else if (key.equals("value") && value instanceof List) {
                        StringBuilder d = new StringBuilder();
                        for (Object o : (List<?>) value) {
                            if (o instanceof String[]) {
                                if (d.length() > 0) {
                                    d.append(',');
                                }
                                d.append(((String[]) o)[1]);
                            }
                        }
                        if (d.length() > 0) {
                            dists = d.toString();
                        }
                    }
                }
            }
            subscribers.append(mapped.replace('/', '.')).append('|').append(bus).append('|').append(dists).append('\n');
        }
        String dot = "org.admany.lc2h.neoforge.";
        String slash = NEO;
        Remapper remapper = new Remapper() {
            @Override
            public String map(String internalName) {
                if (internalName.startsWith(slash)) {
                    return slash + tag + "/" + internalName.substring(slash.length());
                }
                return internalName;
            }

            @Override
            public Object mapValue(Object value) {
                if (value instanceof String) {
                    String s = (String) value;
                    if (s.contains(dot)) {
                        s = s.replace(dot, dot + tag + ".");
                    }
                    if (s.contains(slash)) {
                        s = s.replace(slash, slash + tag + "/");
                    }
                    return s;
                }
                return super.mapValue(value);
            }
        };
        ClassWriter cw = new ClassWriter(0);
        node.accept(new ClassRemapper(cw, remapper));
        return cw.toByteArray();
    }

    private static AnnotationNode removeAnnotation(ClassNode node, String desc) {
        if (node.visibleAnnotations == null) {
            return null;
        }
        AnnotationNode found = null;
        for (Iterator<AnnotationNode> it = node.visibleAnnotations.iterator(); it.hasNext(); ) {
            AnnotationNode a = it.next();
            if (desc.equals(a.desc)) {
                found = a;
                it.remove();
            }
        }
        return found;
    }

    private void addRuntime(Path dir) throws IOException {
        try (var stream = Files.walk(dir)) {
            for (Path p : (Iterable<Path>) stream.filter(Files::isRegularFile)::iterator) {
                String rel = dir.relativize(p).toString().replace('\\', '/');
                if (!rel.endsWith(".class")) {
                    continue;
                }
                byte[] data = Files.readAllBytes(p);
                if (rel.equals("org/admany/lc2h/omni/Lc2hOmniEntry.class")) {
                    ClassNode node = new ClassNode();
                    new ClassReader(data).accept(node, 0);
                    AnnotationNode mod = new AnnotationNode(MOD_DESC);
                    mod.values = new ArrayList<>(List.of("value", "lc2h"));
                    if (node.visibleAnnotations == null) {
                        node.visibleAnnotations = new ArrayList<>();
                    }
                    node.visibleAnnotations.add(mod);
                    ClassWriter cw = new ClassWriter(0);
                    node.accept(cw);
                    data = cw.toByteArray();
                }
                out.put(rel, data);
            }
        }
    }

    private static byte[] read(JarFile jf, ZipEntry e) throws IOException {
        try (InputStream in = jf.getInputStream(e)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            in.transferTo(bos);
            return bos.toByteArray();
        }
    }
}
