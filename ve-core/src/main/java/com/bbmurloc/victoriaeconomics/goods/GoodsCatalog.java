package com.bbmurloc.victoriaeconomics.goods;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

/** Frozen allowlist. The platform validates its actual default item components before activation. */
public final class GoodsCatalog {
    public enum Category { AGRICULTURE, RESOURCE, MATERIAL, FOOD }
    public record Good(String id, String item, Category category, boolean storable, boolean tradable, boolean convertible) {
        public Good {
            requireKey(id);
            requireKey(item);
            Objects.requireNonNull(category);
            if ((tradable || convertible) && !storable) throw new IllegalArgumentException("Invalid good flags");
        }
        public String semanticKey() {
            if (id.equals("ve:machine_tool")) return id + "|ABSTRACT|1|" + storable + "|" + tradable + "|" + convertible;
            return id + "|" + item + "|ITEM|1|empty-patch-v1|" + storable + "|" + tradable + "|" + convertible;
        }
    }

    private final Map<String, Good> goods;
    private final Map<String, Good> items;

    public GoodsCatalog(Collection<Good> definitions, Predicate<String> supportedItem) {
        var byId = new HashMap<String, Good>();
        var byItem = new HashMap<String, Good>();
        if (definitions.isEmpty()) throw new IllegalArgumentException("Empty catalog");
        for (Good good : definitions) {
            if (byId.putIfAbsent(good.id(), good) != null || byItem.putIfAbsent(good.item(), good) != null
                    || !supportedItem.test(good.item())) {
                throw new IllegalArgumentException("Duplicate or unsupported goods definition: " + good.id());
            }
        }
        goods = Map.copyOf(byId);
        items = Map.copyOf(byItem);
    }

    public static GoodsCatalog load(Predicate<String> supportedItem) {
        try (var reader = new BufferedReader(new InputStreamReader(
                Objects.requireNonNull(GoodsCatalog.class.getResourceAsStream("/goods/m1-catalog.txt")), StandardCharsets.UTF_8))) {
            return new GoodsCatalog(reader.lines().filter(line -> !line.isBlank()).map(GoodsCatalog::definition).toList(), supportedItem);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static Good definition(String line) {
        String[] fields = line.split(" +");
        if (fields.length != 6) throw new IllegalArgumentException("Invalid catalog row");
        return new Good(fields[0], fields[1], Category.valueOf(fields[2]),
                flag(fields[3]), flag(fields[4]), flag(fields[5]));
    }

    private static boolean flag(String field) {
        return switch (field) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException("Invalid goods flag");
        };
    }

    public Good require(String id) {
        Good good = goods.get(id);
        if (good == null) throw new IllegalArgumentException("Unknown good: " + id);
        return good;
    }

    public Optional<Good> standardItem(String itemKey, boolean emptyPatch) {
        return emptyPatch ? Optional.ofNullable(items.get(itemKey)).filter(Good::convertible) : Optional.empty();
    }

    public List<Good> definitions() {
        return goods.values().stream().sorted(Comparator.comparing(Good::id)).toList();
    }

    public String fingerprint() {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (Good good : definitions()) {
                digest.update((good.semanticKey() + "\n").getBytes(StandardCharsets.UTF_8));
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static void requireKey(String key) {
        if (key == null || !key.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
            throw new IllegalArgumentException("Invalid goods identifier");
        }
    }

    /** Prototype only. A machine tool has no physical inventory representation. */
    public static GoodsCatalog prototype(Predicate<String> supportedItem) {
        var definitions = new java.util.ArrayList<>(load(supportedItem).definitions());
        definitions.add(new Good("ve:raw_iron", "minecraft:raw_iron", Category.RESOURCE, true, true, false));
        definitions.add(new Good("ve:machine_tool", "ve:machine_tool", Category.MATERIAL, true, true, false));
        return new GoodsCatalog(definitions, id -> id.equals("ve:machine_tool") || supportedItem.test(id));
    }
}
