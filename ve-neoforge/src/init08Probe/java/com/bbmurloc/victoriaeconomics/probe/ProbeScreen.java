package com.bbmurloc.victoriaeconomics.probe;

import com.lowdragmc.lowdraglib2.gui.sync.SyncValue;
import com.lowdragmc.lowdraglib2.gui.sync.rpc.RPCEvent;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Tab;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TabView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.syncdata.SyncValueHolder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

final class ProbeScreen {
    private ProbeScreen() {}

    static ModularUI create(Player player) {
        var body = new UIElement().layout(style -> style.width(210).height(142).paddingAll(6));
        var pages = new TabView();
        var inputs = new UIElement();
        var status = caption("init08.probe.status");
        var count = new SyncValue<>("probe-count", Integer.class, 0);
        count.setAcceptSync(player.level().isClientSide());
        count.setToSync(!player.level().isClientSide());
        status.addSyncValue(count);
        count.addListener(value -> status.setValue(Component.translatable("init08.probe.status", value)));
        var response = new Label();
        var number = new TextField().setText("1");
        var text = new TextField().setText("sample");
        var button = new Button().setText(Component.translatable("init08.probe.refresh"));
        inputs.addChildren(status, number, text, button, response);
        var rows = new ScrollerView();
        rows.layout(style -> style.height(80));
        rows.viewContainer(panel -> {
            for (int row = 1; row <= 30; row++) {
                panel.addChild(new Label().setValue(Component.literal(row + " | synthetic")));
            }
        });
        pages.addTab(new Tab().setText(Component.translatable("init08.probe.inputs")), inputs);
        pages.addTab(new Tab().setText(Component.translatable("init08.probe.rows")), rows);
        var ui = ModularUI.of(UI.of(body.addChild(pages)), player);
        var state = new RequestState();
        var request = button.addRPCEvent(new RPCEvent(
                new SyncValueHolder<?>[]{new SyncValueHolder<>("number", String.class, ""),
                        new SyncValueHolder<>("text", String.class, "")},
                new SyncValueHolder<>("result", String.class, ""),
                values -> {
                    if (!(player instanceof ServerPlayer serverPlayer) || !serverPlayer.hasPermissions(2)
                            || ui.isRemoved() || serverPlayer.containerMenu != ui.getMenu()) {
                        return "init08.probe.denied";
                    }
                    String result = state.tryRequest(values[0], values[1]);
                    if (result.equals("init08.probe.accepted")) {
                        count.setValue((count.getValue() + 1) % 100);
                    }
                    return result;
                }));
        button.setOnClick(event -> {
            if (player.level().isClientSide()) {
                request.<String>send(result -> {
                    if (!ui.isRemoved()) {
                        response.setValue(Component.translatable(result));
                    }
                }, number.getValue(), text.getValue());
            }
        });
        return ui;
    }

    private static Label caption(String key) {
        return new Label().setValue(Component.translatable(key, 0));
    }

    private static final class RequestState {
        private String previous;

        String tryRequest(Object number, Object value) {
            if (!(number instanceof String digits) || !(value instanceof String word)
                    || !digits.matches("[1-9]") || !word.matches("[A-Za-z]{1,16}")) {
                return "init08.probe.invalid";
            }
            if (word.equalsIgnoreCase("fail")) {
                return "init08.probe.failed";
            }
            String request = digits + "/" + word;
            if (request.equals(previous)) {
                return "init08.probe.duplicate";
            }
            previous = request;
            return "init08.probe.accepted";
        }
    }
}
