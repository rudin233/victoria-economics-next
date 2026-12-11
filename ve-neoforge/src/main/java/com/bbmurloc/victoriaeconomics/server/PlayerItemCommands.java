package com.bbmurloc.victoriaeconomics.server;

import com.bbmurloc.victoriaeconomics.item.ItemTransfers;
import com.bbmurloc.victoriaeconomics.item.ItemTransfers.Delivery;
import com.bbmurloc.victoriaeconomics.item.ItemTransfers.Direction;
import com.bbmurloc.victoriaeconomics.item.ItemTransfers.Operation;
import com.bbmurloc.victoriaeconomics.item.ItemTransfers.Request;
import com.bbmurloc.victoriaeconomics.item.ItemTransfers.Slot;
import com.bbmurloc.victoriaeconomics.persistence.sqlite.SqliteItemTransfers.AuditView;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.util.FakePlayer;

final class PlayerItemCommands {
    private static final String ACCEPTANCE_WORLD = "m1-items-acceptance";
    private static final String ACCEPTANCE_PROPERTY = "ve.m1.items.acceptance";
    private static final String ENTRY_PROPERTY = "ve.m1.items.entry";

    private PlayerItemCommands() {}

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = Commands.literal("ve_items");
        for (var direction : Direction.values()) {
            var terms = Commands.argument("owner", UuidArgument.uuid())
                    .then(Commands.argument("good", ResourceLocationArgument.id())
                            .then(Commands.argument("slot", IntegerArgumentType.integer(0, 35))
                                    .then(Commands.argument("quantity", IntegerArgumentType.integer(1))
                                            .then(Commands.argument("request", UuidArgument.uuid())
                                                    .executes(context -> convert(context, direction))))));
            root.then(Commands.literal(direction == Direction.DEPOSIT ? "deposit" : "withdraw")
                    .requires(source -> acceptanceEntry(source.getServer()).isPresent())
                    .then(terms));
        }
        root.then(Commands.literal("pending").requires(source -> source.hasPermission(2))
                .executes(context -> report(context.getSource(), app -> app.itemRecords().pending())));
        root.then(Commands.literal("status").requires(source -> source.hasPermission(2))
                .then(Commands.argument("operation", UuidArgument.uuid()).executes(context ->
                        report(context.getSource(), app -> app.itemRecords().inspect(UuidArgument.getUuid(context, "operation")).stream().toList()))));
        dispatcher.register(root);
    }

    static Optional<BlockPos> acceptanceEntry(MinecraftServer server) {
        if (!Boolean.getBoolean(ACCEPTANCE_PROPERTY) || !server.isDedicatedServer() || !server.usesAuthentication()
                || !Path.of(ACCEPTANCE_WORLD).equals(server.getWorldPath(LevelResource.ROOT).normalize().getFileName())) {
            return Optional.empty();
        }
        String[] coordinates = System.getProperty(ENTRY_PROPERTY, "").split(",", -1);
        if (coordinates.length != 3) return Optional.empty();
        try {
            return Optional.of(new BlockPos(Integer.parseInt(coordinates[0]), Integer.parseInt(coordinates[1]),
                    Integer.parseInt(coordinates[2])));
        } catch (NumberFormatException invalidConfiguration) {
            return Optional.empty();
        }
    }

    private static int convert(CommandContext<CommandSourceStack> context, Direction direction)
            throws CommandSyntaxException {
        var source = context.getSource();
        var server = source.getServer();
        var player = source.getPlayerOrException();
        if (source.source != player || !eligible(server, player)) {
            return reject(source, "An authenticated survival/adventure player at the acceptance depot is required.");
        }
        var app = application();
        if (app == null) return reject(source, "The economic ledger is unavailable.");

        var request = new Request(player.getUUID(), UuidArgument.getUuid(context, "owner"),
                UuidArgument.getUuid(context, "request"), direction, ResourceLocationArgument.getId(context, "good").toString(),
                IntegerArgumentType.getInteger(context, "slot"), IntegerArgumentType.getInteger(context, "quantity"));
        final ItemStack standard;
        try {
            var good = app.goods().require(request.good());
            standard = BuiltInRegistries.ITEM.get(ResourceLocation.parse(good.item())).getDefaultInstance();
            if (!good.convertible() || standard.isEmpty() || !standard.getComponentsPatch().isEmpty()) {
                return reject(source, "The good has no supported standard item.");
            }
        } catch (IllegalArgumentException failure) {
            return reject(source, failure.getMessage());
        }
        ItemStack current = player.getInventory().getItem(request.slot());
        var before = new Slot(itemId(current), current.getCount(), current.getComponentsPatch().isEmpty(),
                standard.getMaxStackSize());
        app.items().convert(request, before, server::execute, op -> apply(server, player, standard, op))
                .whenComplete((op, failure) -> server.execute(() -> {
                    if (failure == null && op.state() == ItemTransfers.State.QUARANTINED) {
                        LogUtils.getLogger().warn("Item conversion requires manual inspection: {}", describe(op));
                    }
                    if (failure != null) {
                        var cause = unwrap(failure);
                        if (!(cause instanceof IllegalArgumentException)) {
                            LogUtils.getLogger().error("Item conversion did not confirm completion for request " + request.id(), cause);
                        }
                        if (server.getPlayerList().getPlayer(player.getUUID()) == player) {
                            reject(source, cause instanceof IllegalArgumentException ? cause.getMessage()
                                    : "Conversion completion was not confirmed. Contact an administrator with request " + request.id());
                        }
                    } else if (server.getPlayerList().getPlayer(player.getUUID()) == player) {
                        if (op.outcome() == ItemTransfers.State.FINALIZED) {
                            source.sendSuccess(() -> Component.literal(describe(op)), false);
                        } else {
                            reject(source, "Conversion not completed. " + describe(op));
                        }
                    }
                }));
        return 1;
    }

    private static Delivery apply(MinecraftServer server, ServerPlayer player, ItemStack standard, Operation op) {
        if (!server.isSameThread()) throw new IllegalStateException("Item conversion requires the server thread");
        if (!eligible(server, player)) return Delivery.NO_CHANGE;
        var plan = op.plan();
        var inventory = player.getInventory();
        ItemStack current = inventory.getItem(plan.slot());
        if (!current.getComponentsPatch().isEmpty()
                || !plan.before().equals(ItemTransfers.slotFingerprint(itemId(current), current.getCount()))) {
            return Delivery.NO_CHANGE;
        }
        ItemStack next = plan.direction() == Direction.DEPOSIT
                ? current.copyWithCount(current.getCount() - plan.quantity()) : standard.copyWithCount(plan.quantity());
        if (!plan.after().equals(ItemTransfers.slotFingerprint(itemId(next), next.getCount()))
                || next.getCount() > next.getMaxStackSize()) return Delivery.NO_CHANGE;
        try {
            var expected = next.isEmpty() ? null : (CompoundTag) next.save(player.registryAccess());
            inventory.setItem(plan.slot(), next.copy());
            inventory.setChanged();
            player.getPersistentData().putString(PlayerItemSnapshot.MARKER, op.id().toString());
            server.playerDataStorage.save(player);
            player.inventoryMenu.broadcastChanges();
            return ItemStack.matches(next, inventory.getItem(plan.slot()))
                    && PlayerItemSnapshot.matches(server.getWorldPath(LevelResource.PLAYER_DATA_DIR), player.getUUID(),
                    op.id(), SharedConstants.getCurrentVersion().getDataVersion().getVersion(), plan.slot(), expected)
                    ? Delivery.SAVED : Delivery.SAVE_UNCONFIRMED;
        } catch (IOException | RuntimeException failure) {
            LogUtils.getLogger().warn("Cannot verify player save for item conversion " + op.id(), failure);
            return Delivery.SAVE_UNCONFIRMED;
        }
    }

    private static boolean eligible(MinecraftServer server, ServerPlayer player) {
        return server.isRunning() && server.getPlayerList().getPlayer(player.getUUID()) == player
                && !player.hasDisconnected() && player.isAlive() && !player.isCreative() && !player.isSpectator()
                && player.level().dimension().equals(Level.OVERWORLD)
                && player.containerMenu == player.inventoryMenu && player.inventoryMenu.getCarried().isEmpty()
                && acceptanceEntry(server).filter(entry -> player.distanceToSqr(
                        entry.getX() + 0.5, entry.getY() + 0.5, entry.getZ() + 0.5) <= 16).isPresent();
    }

    private static String itemId(ItemStack item) {
        return BuiltInRegistries.ITEM.getKey(item.getItem()).toString();
    }

    private static int report(CommandSourceStack source, Function<M1Commands.Application, List<AuditView>> query) {
        var app = application();
        if (app == null) return reject(source, "The economic ledger is unavailable.");
        CompletableFuture.supplyAsync(() -> query.apply(app)).whenComplete((rows, failure) ->
                source.getServer().execute(() -> {
                    if (failure != null) {
                        LogUtils.getLogger().warn("Cannot read item conversion records", unwrap(failure));
                        reject(source, "Cannot read records. Check the server log.");
                    } else if (rows.isEmpty()) {
                        source.sendSuccess(() -> Component.literal("No matching conversion records."), false);
                    } else {
                        for (var row : rows) {
                            source.sendSuccess(() -> Component.literal(describe(row.operation())
                                    + " economicTick=" + row.tick() + " sequence=" + row.sequence()), false);
                        }
                    }
                }));
        return 1;
    }

    private static M1Commands.Application application() {
        var loaded = ServerDatabaseLifecycle.economy();
        return loaded == null || !loaded.isDone() || loaded.isCompletedExceptionally() ? null : loaded.getNow(null);
    }

    private static String describe(Operation op) {
        var plan = op.plan();
        return "operation=" + op.id() + " player=" + plan.player() + " owner=" + plan.key().owner()
                + " " + plan.direction() + " " + plan.key().good() + " x" + plan.quantity() + " slot=" + plan.slot()
                + " state=" + op.state() + " outcome=" + op.outcome() + " detail=" + op.version();
    }

    private static Throwable unwrap(Throwable failure) {
        return failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
    }

    private static int reject(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal(message));
        return 0;
    }
}
