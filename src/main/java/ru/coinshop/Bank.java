package ru.coinshop;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Балансы игроков. Хранятся в папке мира в coinshop.json. */
final class Bank {
    private static final Gson GSON = new Gson();
    private static Map<String, Long> money = new HashMap<>();
    private static Path file;

    static void load(Path path) {
        file = path;
        money = new HashMap<>();
        if (!Files.exists(path)) return;
        try {
            Map<String, Long> data = GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8),
                    new TypeToken<HashMap<String, Long>>() {}.getType());
            if (data != null) money = data;
        } catch (IOException e) {
            // Лучше не запуститься, чем затереть балансы пустым файлом
            throw new UncheckedIOException(e);
        }
    }

    static long get(UUID id) {
        return money.getOrDefault(id.toString(), 0L);
    }

    static void add(UUID id, long amount) {
        money.put(id.toString(), Math.addExact(get(id), amount));
        save();
    }

    static boolean transfer(UUID from, UUID to, long amount) {
        if (amount <= 0 || get(from) < amount) return false;
        money.put(from.toString(), get(from) - amount);
        money.put(to.toString(), Math.addExact(get(to), amount));
        save();
        return true;
    }

    private static void save() {
        try {
            Path tmp = file.resolveSibling("coinshop.json.tmp");
            Files.writeString(tmp, GSON.toJson(money), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
