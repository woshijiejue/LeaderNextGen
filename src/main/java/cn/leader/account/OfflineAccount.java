package cn.leader.account;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

final class OfflineAccount {
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_]{3,16}");
    private static final String[] WORDS = loadWords();

    static boolean valid(String name) {
        return ID.matcher(name).matches();
    }

    private static String[] loadWords() {
        try (var stream = OfflineAccount.class.getResourceAsStream("/assets/leadernextgen/offline-words.txt")) {
            if (stream != null) {
                var words = new String(stream.readAllBytes(), StandardCharsets.UTF_8).strip().split("\\s+");
                if (words.length > 1) return words;
            }
        } catch (IOException ignored) {
            // Keep manual entry and random names available with a damaged resource pack.
        }
        return new String[]{"Pine", "Maple", "Cloud", "River", "Stone", "Otter", "Finch", "Wave"};
    }

    static String randomId() {
        var random = ThreadLocalRandom.current();
        int suffix = random.nextInt(10);
        String tail = switch (suffix) {
            case 0 -> "_";
            case 1 -> "_" + random.nextInt(100);
            case 2, 3, 4 -> Integer.toString(random.nextInt(1000));
            default -> "";
        };
        String first = WORDS[random.nextInt(WORDS.length)];
        if (random.nextBoolean()) return first + tail;
        // Keep both words whole, even with a suffix.
        int room = 16 - first.length() - tail.length();
        for (int i = 0; i < 16; i++) {
            String second = WORDS[random.nextInt(WORDS.length)];
            if (second.length() <= room && !second.equals(first)) return first + second + tail;
        }
        return first + tail;
    }

    static List<String> read(Path file) throws IOException {
        if (Files.isSymbolicLink(file)) throw new IOException();
        if (Files.notExists(file)) return List.of();
        try (var lines = Files.lines(file)) {
            return lines.filter(OfflineAccount::valid).distinct().toList();
        }
    }

    // Persist only the names. Minecraft derives the offline UUID from the exact spelling.
    static List<String> update(Path file, String name, boolean remove) throws IOException {
        if (!valid(name)) throw new IllegalArgumentException("Invalid offline ID");
        var names = new ArrayList<>(read(file));
        names.remove(name);
        if (!remove) names.addFirst(name);
        Files.createDirectories(file.getParent());
        var tmp = Files.createTempFile(file.getParent(), "offline-accounts-", ".tmp");
        try {
            Files.write(tmp, names);
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
        return List.copyOf(names);
    }

    private OfflineAccount() {}
}
