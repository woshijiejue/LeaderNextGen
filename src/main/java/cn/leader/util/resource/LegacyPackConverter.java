package cn.leader.util.resource;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

public final class LegacyPackConverter {
    private static final int MAX_ENTRIES = 50_000;
    private static final int MAX_FILE_BYTES = 32 * 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 512L * 1024 * 1024;
    private static final String TEXTURES = "assets/minecraft/textures/";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Properties NAMES = loadNames();

    public record Result(Path output, int textures, int skipped) {
    }

    public static Result convert(Path source, Path directory, int major, int minor) throws IOException {
        if (major < 1 || minor < 0) throw new IOException("无法识别当前游戏的材质包版本");
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, ".legacy-", ".tmp");
        try (Source input = new Source(source)) {
            String root = input.root();
            JsonObject metadata;
            try {
                metadata = JsonParser.parseString(new String(input.read(root + "pack.mcmeta"), StandardCharsets.UTF_8))
                        .getAsJsonObject().getAsJsonObject("pack");
                if (metadata == null || metadata.get("pack_format").getAsInt() != 1) {
                    throw new IOException("请选择 pack_format 为 1 的 1.8.9 材质包");
                }
            } catch (RuntimeException exception) {
                throw new IOException("pack.mcmeta 格式无效", exception);
            }
            int converted = 0;
            int skipped = 0;
            Set<String> written = new HashSet<>();
            try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(temporary), StandardCharsets.UTF_8)) {
                JsonObject pack = new JsonObject();
                String description = metadata.has("description") && metadata.get("description").isJsonPrimitive()
                        ? metadata.get("description").getAsString() : source.getFileName().toString();
                pack.addProperty("description", description + " · 1.8.9 兼容");
                JsonArray format = new JsonArray();
                format.add(major);
                format.add(minor);
                pack.add("min_format", format);
                pack.add("max_format", format.deepCopy());
                JsonObject document = new JsonObject();
                document.add("pack", pack);
                put(output, written, "pack.mcmeta", GSON.toJson(document).getBytes(StandardCharsets.UTF_8));
                if (input.contains(root + "pack.png")) put(output, written, "pack.png", input.read(root + "pack.png"));
                for (String entry : input.entries()) {
                    if (!entry.startsWith(root + "assets/")) continue;
                    String relative = entry.substring(root.length());
                    if (relative.equals(TEXTURES + "gui/icons.png") || relative.equals(TEXTURES + "gui/widgets.png")) {
                        byte[] bytes = input.read(entry);
                        BufferedImage image = readGuiAtlas(bytes);
                        if (image == null) {
                            skipped++;
                            continue;
                        }
                        try {
                            converted += splitGui(output, written, relative, image);
                        } finally {
                            image.flush();
                        }
                        continue;
                    }
                    if (!relative.endsWith(".png")) {
                        if (!relative.endsWith(".png.mcmeta")) skipped++;
                        continue;
                    }
                    String target = mapTexture(relative);
                    if (target == null || LegacyPackConverter.class.getResource("/" + target) == null) {
                        skipped++;
                        continue;
                    }
                    if (written.contains(target)) continue;
                    put(output, written, target, input.read(entry));
                    converted++;
                    if (input.contains(entry + ".mcmeta")) {
                        try {
                            JsonObject old = JsonParser.parseString(new String(input.read(entry + ".mcmeta"), StandardCharsets.UTF_8)).getAsJsonObject();
                            if (old.has("animation")) {
                                JsonObject animation = new JsonObject();
                                animation.add("animation", old.get("animation"));
                                put(output, written, target + ".mcmeta", GSON.toJson(animation).getBytes(StandardCharsets.UTF_8));
                            }
                        } catch (RuntimeException exception) {
                            skipped++;
                        }
                    }
                }
            }
            if (converted == 0) throw new IOException("没有找到可转换的贴图，原包未修改");
            String base = source.getFileName().toString().replaceFirst("(?i)[.]zip$", "");
            if (base.length() > 100) base = base.substring(0, 100);
            Path destination = directory.resolve(base + "-1.8.9-compat.zip");
            for (int index = 2; Files.exists(destination); index++) {
                destination = directory.resolve(base + "-1.8.9-compat-" + index + ".zip");
            }
            Files.move(temporary, destination);
            return new Result(destination, converted, skipped);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    static String mapTexture(String path) {
        if (!path.startsWith(TEXTURES) || !path.endsWith(".png")) return null;
        String local = path.substring(TEXTURES.length());
        String category = local.startsWith("items/") ? "item" : local.startsWith("blocks/") ? "block" : null;
        if (category != null) {
            String name = local.substring(local.indexOf('/') + 1, local.length() - 4);
            String mapped = NAMES.getProperty(category + "." + name);
            if (mapped == null && category.equals("block")) {
                String[][] families = {{"wool_colored_", "_wool"}, {"glass_pane_top_", "_stained_glass_pane_top"},
                        {"glass_", "_stained_glass"}, {"hardened_clay_stained_", "_terracotta"}};
                for (String[] family : families) {
                    if (name.startsWith(family[0])) {
                        String color = name.substring(family[0].length());
                        if (color.equals("silver")) color = "light_gray";
                        mapped = color + family[1];
                        break;
                    }
                }
                if (name.startsWith("wheat_stage_")) mapped = name.replace("wheat_stage_", "wheat_stage");
                if (name.startsWith("carrots_stage_")) mapped = name.replace("carrots_stage_", "carrots_stage");
                if (name.startsWith("potatoes_stage_")) mapped = name.replace("potatoes_stage_", "potatoes_stage");
            }
            return TEXTURES + category + "/" + (mapped == null ? name : mapped) + ".png";
        }
        if (local.startsWith("models/armor/")) {
            String armor = local.substring(13, local.length() - 4);
            int layer = armor.indexOf("_layer_");
            if (layer < 0) return null;
            String material = armor.substring(0, layer);
            String suffix = armor.substring(layer + 7);
            if (!suffix.matches("[12](_overlay)?")) return null;
            if (material.equals("chain")) material = "chainmail";
            return TEXTURES + "entity/equipment/" + (suffix.startsWith("2") ? "humanoid_leggings/" : "humanoid/")
                    + material + (suffix.endsWith("overlay") ? "_overlay" : "") + ".png";
        }
        if (local.equals("entity/arrow.png")) return TEXTURES + "entity/projectiles/arrow.png";
        if (local.equals("misc/enchanted_item_glint.png")) return TEXTURES + "misc/enchanted_glint_item.png";
        if (local.startsWith("gui/") || local.startsWith("font/") || local.startsWith("particle/")) return null;
        return path;
    }

    private static BufferedImage readGuiAtlas(byte[] bytes) {
        try (var stream = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            if (stream == null) return null;
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) return null;
            var reader = readers.next();
            try {
                reader.setInput(stream);
                int w = reader.getWidth(0);
                int h = reader.getHeight(0);
                if (w < 256 || w != h || w % 256 != 0 || (long) w * h > 16_777_216L) {
                    return null;
                }
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException exception) {
            return null;
        }
    }

    private static int splitGui(ZipOutputStream output, Set<String> written, String path, BufferedImage image) throws IOException {
        int scale = image.getWidth() / 256;
        Map<String, int[]> sprites = new LinkedHashMap<>();
        if (path.endsWith("widgets.png")) {
            sprites.put("hotbar", new int[]{0, 0, 182, 22});
            sprites.put("hotbar_selection", new int[]{0, 22, 24, 22});
        } else {
            sprites.put("crosshair", new int[]{0, 0, 15, 15});
            sprites.put("armor_empty", new int[]{16, 9, 9, 9});
            sprites.put("armor_half", new int[]{25, 9, 9, 9});
            sprites.put("armor_full", new int[]{34, 9, 9, 9});
            sprites.put("food_empty", new int[]{16, 27, 9, 9});
            sprites.put("food_half", new int[]{61, 27, 9, 9});
            sprites.put("food_full", new int[]{52, 27, 9, 9});
            sprites.put("food_empty_hunger", new int[]{133, 27, 9, 9});
            sprites.put("food_half_hunger", new int[]{97, 27, 9, 9});
            sprites.put("food_full_hunger", new int[]{88, 27, 9, 9});
            sprites.put("experience_bar_background", new int[]{0, 64, 182, 5});
            sprites.put("experience_bar_progress", new int[]{0, 69, 182, 5});
            for (int hardcore = 0; hardcore < 2; hardcore++) {
                String prefix = hardcore == 1 ? "hardcore_" : "";
                int y = hardcore == 1 ? 45 : 0;
                String container = hardcore == 1 ? "container_hardcore" : "container";
                sprites.put("heart/" + container, new int[]{16, y, 9, 9});
                sprites.put("heart/" + container + "_blinking", new int[]{25, y, 9, 9});
                sprites.put("heart/" + prefix + "full", new int[]{52, y, 9, 9});
                sprites.put("heart/" + prefix + "half", new int[]{61, y, 9, 9});
                sprites.put("heart/" + prefix + "full_blinking", new int[]{70, y, 9, 9});
                sprites.put("heart/" + prefix + "half_blinking", new int[]{79, y, 9, 9});
                String[] types = {"poisoned", "withered", "absorbing"};
                int[] offsets = {88, 124, 160};
                for (int i = 0; i < types.length; i++) {
                    String key = "heart/" + types[i] + "_" + prefix;
                    sprites.put(key + "full", new int[]{offsets[i], y, 9, 9});
                    sprites.put(key + "half", new int[]{offsets[i] + 9, y, 9, 9});
                    sprites.put(key + "full_blinking", new int[]{i == 2 ? offsets[i] : offsets[i] + 18, y, 9, 9});
                    sprites.put(key + "half_blinking", new int[]{i == 2 ? offsets[i] + 9 : offsets[i] + 27, y, 9, 9});
                }
            }
        }
        int count = 0;
        for (var sprite : sprites.entrySet()) {
            String target = TEXTURES + "gui/sprites/hud/" + sprite.getKey() + ".png";
            if (LegacyPackConverter.class.getResource("/" + target) == null || written.contains(target)) continue;
            int[] r = sprite.getValue();
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            ImageIO.write(image.getSubimage(r[0] * scale, r[1] * scale, r[2] * scale, r[3] * scale), "png", data);
            put(output, written, target, data.toByteArray());
            count++;
        }
        return count;
    }

    private static void put(ZipOutputStream output, Set<String> written, String name, byte[] bytes) throws IOException {
        if (!written.add(name)) return;
        output.putNextEntry(new ZipEntry(name));
        output.write(bytes);
        output.closeEntry();
    }

    private static Properties loadNames() {
        Properties names = new Properties();
        try (InputStream stream = LegacyPackConverter.class.getResourceAsStream("/assets/leadernextgen/compat/legacy-textures.properties")) {
            if (stream == null) throw new IOException("Missing legacy texture mappings");
            names.load(stream);
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
        return names;
    }

    private static final class Source implements AutoCloseable {
        private final Map<String, Path> files = new LinkedHashMap<>();
        private final Map<String, ZipEntry> entries = new LinkedHashMap<>();
        private ZipFile zip;
        private long bytesRead;

        private Source(Path source) throws IOException {
            try {
                if (Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) {
                    try (var paths = Files.walk(source, 32)) {
                        var iterator = paths.iterator();
                        while (iterator.hasNext()) {
                            Path path = iterator.next();
                            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) continue;
                            String name = source.relativize(path).toString().replace((char) 92, '/');
                            validate(name);
                            files.put(name, path);
                            if (files.size() > MAX_ENTRIES) throw new IOException("材质包文件过多");
                        }
                    }
                } else if (Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS) && source.toString().toLowerCase(Locale.ROOT).endsWith(".zip")) {
                    zip = new ZipFile(source.toFile(), StandardCharsets.UTF_8);
                    var iterator = zip.entries();
                    int count = 0;
                    while (iterator.hasMoreElements()) {
                        ZipEntry entry = iterator.nextElement();
                        if (++count > MAX_ENTRIES) throw new IOException("材质包文件过多");
                        String name = entry.getName();
                        validate(name);
                        if (!entry.isDirectory() && entries.putIfAbsent(name, entry) != null) throw new IOException("材质包包含重复路径");
                    }
                } else {
                    throw new IOException("请选择 ZIP 文件或已解压的材质包文件夹");
                }
            } catch (IOException | RuntimeException exception) {
                close();
                throw exception;
            }
        }

        private static void validate(String name) throws IOException {
            if (name.startsWith("/") || name.indexOf(92) >= 0 || name.contains(":") || name.indexOf(0) >= 0) throw new IOException("材质包路径无效");
            for (String segment : name.split("/")) {
                if (segment.equals("..") || segment.equals(".")) throw new IOException("材质包包含不安全路径");
            }
        }

        private Set<String> entries() {
            return zip == null ? files.keySet() : entries.keySet();
        }

        private boolean contains(String name) {
            return entries().contains(name);
        }

        private String root() throws IOException {
            if (contains("pack.mcmeta")) return "";
            List<String> roots = entries().stream().filter(name -> name.endsWith("/pack.mcmeta")).toList();
            if (roots.size() != 1) throw new IOException("找不到唯一的 pack.mcmeta，请选择一个完整材质包");
            return roots.getFirst().substring(0, roots.getFirst().length() - 11);
        }

        private byte[] read(String name) throws IOException {
            try (InputStream stream = zip == null ? Files.newInputStream(files.get(name)) : zip.getInputStream(entries.get(name))) {
                int limit = name.endsWith(".mcmeta") ? 1024 * 1024 : MAX_FILE_BYTES;
                byte[] data = stream.readNBytes(limit + 1);
                bytesRead += data.length;
                if (data.length > limit || bytesRead > MAX_TOTAL_BYTES) throw new IOException("材质包解压后的数据过大");
                return data;
            }
        }

        @Override
        public void close() throws IOException {
            if (zip != null) zip.close();
        }
    }

    private LegacyPackConverter() {
    }
}
