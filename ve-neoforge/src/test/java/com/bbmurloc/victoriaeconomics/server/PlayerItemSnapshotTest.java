package com.bbmurloc.victoriaeconomics.server;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.*;

class PlayerItemSnapshotTest {
    @TempDir Path directory;
    private final UUID player = UUID.randomUUID();
    private final UUID operation = UUID.randomUUID();
    private Path current() { return directory.resolve(player + ".dat"); }

    @Test
    void confirmsOnlyTheRequestedSaveAndSlot() throws Exception {
        write(current(), operation, 3955, item(3));
        assertThat(matches(item(3))).isTrue();
        assertThat(matches(item(4))).isFalse();
        assertThat(matches(null)).isFalse();
        write(current(), UUID.randomUUID(), 3955, item(3));
        assertThat(matches(item(3))).isFalse();
        write(current(), operation, 3956, item(3));
        assertThat(matches(item(3))).isFalse();
    }

    @Test
    void emptySlotMustBeAbsentAndDuplicateOrModifiedSlotsDoNotConfirm() throws Exception {
        write(current(), operation, 3955);
        assertThat(matches(null)).isTrue();
        write(current(), operation, 3955, item(3), item(3));
        assertThat(matches(item(3))).isFalse();
        var renamed = item(3);
        var components = new CompoundTag();
        components.putString("minecraft:custom_name", "Changed");
        renamed.put("components", components);
        write(current(), operation, 3955, renamed);
        assertThat(matches(item(3))).isFalse();
    }

    @Test
    void doesNotUseBackupIfTheFormalFileIsMissingOrUnreadable() throws Exception {
        write(directory.resolve(player + ".dat_old"), operation, 3955, item(3));
        assertThatThrownBy(() -> matches(item(3))).isInstanceOf(IOException.class);
        Files.writeString(current(), "invalid compressed NBT");
        assertThatThrownBy(() -> matches(item(3))).isInstanceOf(IOException.class);
    }

    private boolean matches(CompoundTag item) throws IOException {
        return PlayerItemSnapshot.matches(directory, player, operation, 3955, 2, item);
    }

    private void write(Path path, UUID marker, int version, CompoundTag... selected) throws IOException {
        var root = new CompoundTag();
        root.putUUID("UUID", player);
        root.putInt("DataVersion", version);
        var data = new CompoundTag();
        data.putString(PlayerItemSnapshot.MARKER, marker.toString());
        root.put("NeoForgeData", data);
        var inventory = new ListTag();
        for (var item : selected) {
            var tag = item.copy();
            tag.putByte("Slot", (byte) 2);
            inventory.add(tag);
        }
        root.put("Inventory", inventory);
        NbtIo.writeCompressed(root, path);
    }

    private static CompoundTag item(int count) {
        var item = new CompoundTag();
        item.putString("id", "minecraft:iron_ingot");
        item.putInt("count", count);
        return item;
    }
}
