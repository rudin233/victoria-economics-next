package com.bbmurloc.victoriaeconomics.storage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import net.minecraft.Util;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.attachment.AttachmentHolder;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.attachment.IAttachmentSerializer;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Headless file experiment. No player, server, game world or SQLite is instantiated. */
class PlayerStorageFeasibilityTest {
    private static final int DATA_VERSION = 3955; // Locked Minecraft 1.21.1 version.json.
    private static final String ATTACHMENTS = "neoforge:attachments";
    private static final String RECEIPT = "ve_spike:receipt";
    private static final int HALTED = 57;

    @TempDir
    Path directory;

    private final Binding binding = new Binding(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "1".repeat(64));

    @Test
    void matchingReceiptAndInventoryAreReadableTogetherFromTheFormalFile() throws Exception {
        install(snapshot(binding, 1, 20, Marker.APPLIED));
        install(snapshot(binding, 2, 18, Marker.APPLIED));

        assertThat(inspect(current(directory, binding), binding, 2, Marker.APPLIED)).isEqualTo(Reading.MATCH);
        assertThat(inspect(backup(directory, binding), binding, 1, Marker.APPLIED)).isEqualTo(Reading.MATCH);
        assertThat(inspect(backup(directory, binding), binding, 2, Marker.APPLIED)).isEqualTo(Reading.MISMATCH);
        assertThat(read(current(directory, binding)).getList("Inventory", Tag.TAG_COMPOUND).getCompound(0).getInt("count"))
                .isEqualTo(18);
    }

    @ParameterizedTest
    @EnumSource(CrashPoint.class)
    void realProcessExitOnlyRecognizesEvidenceInTheFormalFile(CrashPoint point) throws Exception {
        install(snapshot(binding, 1, 20, Marker.APPLIED));
        var commandPath = directory.resolve("probe.args");
        String[] arguments = { "-cp", System.getProperty("ve.spike.testClasspath"), SaveProbe.class.getName(),
                directory.toString(), binding.ledger().toString(), binding.player().toString(),
                binding.operation().toString(), binding.plan(), point.name() };
        Files.write(commandPath, java.util.Arrays.stream(arguments).map(PlayerStorageFeasibilityTest::quoted).toList(),
                StandardCharsets.UTF_8);
        Path log = directory.resolve("child.log");
        var child = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "@" + commandPath)
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertThat(child.waitFor(25, TimeUnit.SECONDS)).isTrue();
            assertThat(child.exitValue()).withFailMessage(new String(Files.readAllBytes(log), StandardCharsets.UTF_8))
                    .isEqualTo(HALTED);
        } finally {
            if (child.isAlive()) child.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
        }

        boolean replaced = point == CrashPoint.AFTER_REPLACE;
        assertThat(inspect(current(directory, binding), binding, 2, Marker.APPLIED))
                .isEqualTo(replaced ? Reading.MATCH : Reading.MISMATCH);
        if (replaced) {
            assertThat(inspect(backup(directory, binding), binding, 1, Marker.APPLIED)).isEqualTo(Reading.MATCH);
        } else {
            assertThat(inspect(current(directory, binding), binding, 1, Marker.APPLIED)).isEqualTo(Reading.MATCH);
        }
        if (point == CrashPoint.AFTER_TEMP_WRITE) {
            try (var files = Files.list(directory)) {
                var orphan = files.filter(path -> path.getFileName().toString().startsWith(binding.player() + "-"))
                        .findFirst().orElseThrow();
                assertThat(inspect(orphan, binding, 2, Marker.APPLIED)).isEqualTo(Reading.MATCH);
            }
        }
    }

    @Test
    void voidReplaceCanReturnEvenWhenNewSnapshotWasNotInstalled() throws Exception {
        install(snapshot(binding, 1, 20, Marker.APPLIED));
        Path blockedBackup = Files.createDirectory(backup(directory, binding));
        Files.writeString(blockedBackup.resolve("blocker"), "Injected nonempty target directory");
        Path candidate = temporary(directory, binding, snapshot(binding, 2, 18, Marker.APPLIED));

        // Same void helper used by PlayerDataStorage. No completion hook is needed to show this false positive.
        Util.safeReplaceFile(current(directory, binding), candidate, blockedBackup);

        assertThat(inspect(current(directory, binding), binding, 2, Marker.APPLIED)).isEqualTo(Reading.MISMATCH);
        assertThat(inspect(current(directory, binding), binding, 1, Marker.APPLIED)).isEqualTo(Reading.MATCH);
        assertThat(inspect(candidate, binding, 2, Marker.APPLIED)).isEqualTo(Reading.MATCH);
    }

    @Test
    void failureInstallingTheNewFileRestoresThePreviousPrimary() throws Exception {
        install(snapshot(binding, 1, 20, Marker.APPLIED));
        Path missingCandidate = directory.resolve("missing-candidate.dat");
        assertThat(Util.safeReplaceOrMoveFile(current(directory, binding), missingCandidate,
                backup(directory, binding), false)).isFalse();
        assertThat(inspect(current(directory, binding), binding, 1, Marker.APPLIED)).isEqualTo(Reading.MATCH);
        assertThat(inspect(current(directory, binding), binding, 2, Marker.APPLIED)).isEqualTo(Reading.MISMATCH);
    }

    @Test
    void unreadablePrimaryAndReadableFallbackDoNotAuthorizeRecovery() throws Exception {
        install(snapshot(binding, 1, 20, Marker.APPLIED));
        install(snapshot(binding, 2, 18, Marker.APPLIED));
        Files.writeString(current(directory, binding), "invalid gzip");
        assertThat(inspect(current(directory, binding), binding, 2, Marker.APPLIED)).isEqualTo(Reading.UNREADABLE);
        assertThat(inspect(backup(directory, binding), binding, 1, Marker.APPLIED)).isEqualTo(Reading.MATCH);
        assertThat(inspect(backup(directory, binding), binding, 2, Marker.APPLIED)).isEqualTo(Reading.MISMATCH);
    }

    @Test
    void incompleteSerializationWrongVersionAndSlotMismatchFailClosed() throws Exception {
        var wrongReceiptVersion = snapshot(binding, 2, 18, Marker.APPLIED);
        receipt(wrongReceiptVersion).putInt("format", 99);
        install(wrongReceiptVersion);
        assertThat(inspect(current(directory, binding), binding, 2, Marker.APPLIED)).isEqualTo(Reading.VERSION);

        var wrongMinecraftVersion = snapshot(binding, 2, 18, Marker.APPLIED);
        wrongMinecraftVersion.putInt("DataVersion", DATA_VERSION + 1);
        install(wrongMinecraftVersion);
        assertThat(inspect(current(directory, binding), binding, 2, Marker.APPLIED)).isEqualTo(Reading.VERSION);

        var wrongSlot = snapshot(binding, 3, 18, Marker.APPLIED);
        wrongSlot.getList("Inventory", Tag.TAG_COMPOUND).getCompound(0).putInt("count", 19);
        install(wrongSlot);
        assertThat(inspect(current(directory, binding), binding, 3, Marker.APPLIED)).isEqualTo(Reading.MISMATCH);
        assertThat(inspect(current(directory, binding),
                new Binding(binding.ledger(), binding.player(), UUID.randomUUID(), binding.plan()),
                3, Marker.APPLIED)).isEqualTo(Reading.MISMATCH);
        var jointlyChanged = snapshot(binding, 3, 19, Marker.APPLIED);
        install(jointlyChanged);
        assertThat(inspect(current(directory, binding), binding, 3, Marker.APPLIED)).isEqualTo(Reading.MISMATCH);
    }

    @Test
    void realAttachmentSerializerMayOmitReceiptWhileInventoryStillPersists() throws Exception {
        var provider = HolderLookup.Provider.create(Stream.empty());
        var type = AttachmentType.builder(() -> new CompoundTag())
                .serialize(new IAttachmentSerializer<CompoundTag, CompoundTag>() {
                    @Override
                    public CompoundTag read(IAttachmentHolder holder, CompoundTag tag, HolderLookup.Provider registries) {
                        return tag.copy();
                    }

                    @Override
                    public CompoundTag write(CompoundTag tag, HolderLookup.Provider registries) {
                        if (tag.getBoolean("fail")) throw new IllegalStateException("Injected receipt serialization failure");
                        return tag.copy();
                    }
                }).build();
        Registry.register(NeoForgeRegistries.ATTACHMENT_TYPES, ResourceLocation.parse(RECEIPT), type);
        var holder = new AttachmentHolder() {};
        var tag = snapshot(binding, 2, 18, Marker.APPLIED);
        CompoundTag value = receipt(tag).copy();
        holder.setData(type, value);
        tag.put(ATTACHMENTS, holder.serializeAttachments(provider));
        install(tag);
        assertThat(inspect(current(directory, binding), binding, 2, Marker.APPLIED)).isEqualTo(Reading.MATCH);

        value.putBoolean("fail", true);
        assertThat(holder.serializeAttachments(provider)).isNull();
        tag.remove(ATTACHMENTS);
        install(tag);
        assertThat(read(current(directory, binding)).getList("Inventory", Tag.TAG_COMPOUND).size()).isEqualTo(1);
        assertThat(inspect(current(directory, binding), binding, 2, Marker.APPLIED)).isEqualTo(Reading.MISSING);
    }

    @Test
    void admissionModelRejectsMissingOrStaleEvidenceAfterSnapshotReloadOrClone() throws Exception {
        install(snapshot(binding, 1, 20, Marker.APPLIED));
        install(snapshot(binding, 2, 18, Marker.APPLIED));
        var retained = read(current(directory, binding));
        // No login/clone is invoked. These are fixture shapes the durable fence would have to handle.
        assertThat(inspect(backup(directory, binding), binding, 2, Marker.APPLIED)).isEqualTo(Reading.MISMATCH);
        retained.remove(ATTACHMENTS);
        install(retained);
        assertThat(inspect(current(directory, binding), binding, 2, Marker.APPLIED)).isEqualTo(Reading.MISSING);

        var copiedReceipt = snapshot(binding, 2, 18, Marker.APPLIED);
        copiedReceipt.put("Inventory", new ListTag());
        install(copiedReceipt);
        assertThat(inspect(current(directory, binding), binding, 2, Marker.APPLIED)).isEqualTo(Reading.MISMATCH);
    }

    @Test
    void oneExecutorSerializesTwoSaveRequestsButLaterSavesCanSupersedeEvidence() throws Exception {
        install(snapshot(binding, 1, 20, Marker.APPLIED));
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var writer = Executors.newSingleThreadExecutor()) {
            var first = writer.submit(() -> {
                Path staged = temporary(directory, binding, snapshot(binding, 2, 18, Marker.APPLIED));
                entered.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Save gate timeout");
                replace(directory, binding, staged);
                return inspect(current(directory, binding), binding, 2, Marker.APPLIED);
            });
            try {
                assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
                var next = writer.submit(() -> {
                    install(snapshot(binding, 3, 18, Marker.APPLIED));
                    return inspect(current(directory, binding), binding, 3, Marker.APPLIED);
                });
                assertThat(next.isDone()).isFalse();
                assertThat(inspect(current(directory, binding), binding, 1, Marker.APPLIED)).isEqualTo(Reading.MATCH);
                release.countDown();
                assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(Reading.MATCH);
                assertThat(next.get(10, TimeUnit.SECONDS)).isEqualTo(Reading.MATCH);
            } finally {
                release.countDown();
            }
        }
        assertThat(inspect(current(directory, binding), binding, 2, Marker.APPLIED)).isEqualTo(Reading.MISMATCH);
        assertThat(inspect(backup(directory, binding), binding, 2, Marker.APPLIED)).isEqualTo(Reading.MATCH);

        var overwritten = snapshot(binding, 4, 18, Marker.APPLIED);
        overwritten.remove(ATTACHMENTS);
        install(overwritten);
        assertThat(inspect(current(directory, binding), binding, 4, Marker.APPLIED)).isEqualTo(Reading.MISSING);
    }

    @Test
    void finalizedOperationWaitsForReleaseEvidenceAndLateProofDoesNotMatch() throws Exception {
        install(snapshot(binding, 2, 18, Marker.APPLIED));
        // The test presents a finalized DB fact; this experiment has no DB and cannot authorize unlock.
        assertThat(inspect(current(directory, binding), binding, 3, Marker.RELEASED)).isEqualTo(Reading.MISMATCH);

        var released = snapshot(binding, 3, 18, Marker.RELEASED);
        // Normal inventory can change again after logical release. The release is tied to outcome and version.
        released.getList("Inventory", Tag.TAG_COMPOUND).getCompound(0).putInt("count", 11);
        install(released);
        assertThat(inspect(current(directory, binding), binding, 3, Marker.RELEASED)).isEqualTo(Reading.MATCH);
        assertThat(inspect(current(directory, binding), binding, 2, Marker.APPLIED)).isEqualTo(Reading.MISMATCH);
        assertThat(inspect(current(directory, binding),
                new Binding(binding.ledger(), binding.player(), UUID.randomUUID(), binding.plan()),
                3, Marker.RELEASED)).isEqualTo(Reading.MISMATCH);

        var inconsistent = snapshot(binding, 3, 18, Marker.RELEASED);
        receipt(inconsistent).putString("outcome", "ABORTED");
        install(inconsistent);
        assertThat(inspect(current(directory, binding), binding, 3, Marker.RELEASED)).isEqualTo(Reading.MISMATCH);
    }

    private void install(CompoundTag snapshot) throws IOException {
        replace(directory, binding, temporary(directory, binding, snapshot));
    }

    private static Path temporary(Path dir, Binding binding, CompoundTag snapshot) throws IOException {
        Path staged = Files.createTempFile(dir, binding.player() + "-", ".dat");
        NbtIo.writeCompressed(snapshot, staged);
        return staged;
    }

    private static void replace(Path dir, Binding binding, Path staged) throws IOException {
        if (!Util.safeReplaceOrMoveFile(current(dir, binding), staged, backup(dir, binding), false)) {
            throw new IOException("Platform replacement returned false");
        }
    }

    private static Path current(Path dir, Binding binding) { return dir.resolve(binding.player() + ".dat"); }
    private static Path backup(Path dir, Binding binding) { return dir.resolve(binding.player() + ".dat_old"); }

    private static CompoundTag slot(int count) {
        var item = new CompoundTag();
        item.putByte("Slot", (byte) 0);
        item.putString("id", "minecraft:iron_ingot");
        item.putInt("count", count);
        return item;
    }

    private static CompoundTag snapshot(Binding binding, long generation, int count, Marker marker) {
        var item = slot(count);
        var inventory = new ListTag();
        inventory.add(item);

        var value = new CompoundTag();
        value.putInt("format", 1);
        value.putUUID("ledger", binding.ledger());
        value.putUUID("player", binding.player());
        value.putUUID("operation", binding.operation());
        value.putString("plan", binding.plan());
        value.putLong("generation", generation);
        value.putString("marker", marker.name());
        value.putString("slotHash", fingerprint(item));
        if (marker == Marker.RELEASED) value.putString("outcome", "FINALIZED");

        var attachments = new CompoundTag();
        attachments.put(RECEIPT, value);
        var root = new CompoundTag();
        root.putInt("DataVersion", DATA_VERSION);
        root.putUUID("UUID", binding.player());
        root.putLong("ve_spike_generation", generation);
        root.put("Inventory", inventory);
        root.put(ATTACHMENTS, attachments);
        return root;
    }

    private static CompoundTag receipt(CompoundTag root) {
        return root.getCompound(ATTACHMENTS).getCompound(RECEIPT);
    }

    private static CompoundTag read(Path path) throws IOException {
        return NbtIo.readCompressed(path, NbtAccounter.create(256 * 1024));
    }

    private static Reading inspect(Path path, Binding expected, long generation, Marker marker) {
        if (Files.notExists(path)) return Reading.MISSING;
        CompoundTag root;
        try {
            root = read(path); // Open a new handle. In crash tests, this runs outside the writer JVM.
        } catch (IOException | RuntimeException failure) {
            return Reading.UNREADABLE;
        }
        if (!root.contains(ATTACHMENTS, Tag.TAG_COMPOUND)
                || !root.getCompound(ATTACHMENTS).contains(RECEIPT, Tag.TAG_COMPOUND)) return Reading.MISSING;
        CompoundTag value = receipt(root);
        if (!root.contains("DataVersion", Tag.TAG_INT) || root.getInt("DataVersion") != DATA_VERSION
                || !value.contains("format", Tag.TAG_INT) || value.getInt("format") != 1) return Reading.VERSION;
        if (!hasIdentity(root, "UUID", expected.player()) || !hasIdentity(value, "player", expected.player())
                || !hasIdentity(value, "ledger", expected.ledger()) || !hasIdentity(value, "operation", expected.operation())
                || !expected.plan().equals(value.getString("plan")) || !marker.name().equals(value.getString("marker"))
                || root.getLong("ve_spike_generation") != generation || value.getLong("generation") != generation) {
            return Reading.MISMATCH;
        }
        if (marker == Marker.RELEASED) {
            return "FINALIZED".equals(value.getString("outcome")) ? Reading.MATCH : Reading.MISMATCH;
        }
        var items = root.getList("Inventory", Tag.TAG_COMPOUND);
        String hash = items.size() == 1 ? fingerprint(items.getCompound(0)) : null;
        // Independent fixture expectation, kept outside the candidate file. A self-consistent wrong file must fail.
        String planSlotHash = fingerprint(slot(generation == 1 ? 20 : 18));
        return planSlotHash.equals(hash) && planSlotHash.equals(value.getString("slotHash"))
                ? Reading.MATCH : Reading.MISMATCH;
    }

    private static boolean hasIdentity(CompoundTag tag, String key, UUID expected) {
        return tag.hasUUID(key) && expected.equals(tag.getUUID(key));
    }

    /** This fixture accepts one component-free slot. It is not an ItemStack or multi-slot canonicalization API. */
    private static String fingerprint(CompoundTag item) {
        if (!item.getAllKeys().equals(Set.of("Slot", "id", "count"))
                || !item.contains("Slot", Tag.TAG_BYTE) || !item.contains("id", Tag.TAG_STRING)
                || !item.contains("count", Tag.TAG_INT)) {
            return null;
        }
        String canonical = item.getByte("Slot") + "\u0000" + item.getString("id") + "\u0000" + item.getInt("count");
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static String quoted(String argument) {
        return "\"" + argument.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private record Binding(UUID ledger, UUID player, UUID operation, String plan) {}
    private enum Marker { APPLIED, RELEASED }
    private enum Reading { MATCH, MISSING, UNREADABLE, VERSION, MISMATCH }
    private enum CrashPoint { BEFORE_RECEIPT, AFTER_TEMP_WRITE, AFTER_REPLACE }

    public static final class SaveProbe {
        public static void main(String[] args) throws IOException {
            var point = CrashPoint.valueOf(args[5]);
            if (point == CrashPoint.BEFORE_RECEIPT) Runtime.getRuntime().halt(HALTED);
            Path dir = Path.of(args[0]);
            var binding = new Binding(UUID.fromString(args[1]), UUID.fromString(args[2]), UUID.fromString(args[3]), args[4]);
            Path stage = temporary(dir, binding, snapshot(binding, 2, 18, Marker.APPLIED));
            if (point == CrashPoint.AFTER_TEMP_WRITE) Runtime.getRuntime().halt(HALTED);
            replace(dir, binding, stage);
            Runtime.getRuntime().halt(HALTED);
        }
    }
}
