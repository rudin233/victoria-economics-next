package com.bbmurloc.victoriaeconomics.probe;

import com.mojang.brigadier.Command;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import xyz.jpenilla.squaremap.api.Key;
import xyz.jpenilla.squaremap.api.Point;
import xyz.jpenilla.squaremap.api.SimpleLayerProvider;
import xyz.jpenilla.squaremap.api.SquaremapProvider;
import xyz.jpenilla.squaremap.api.WorldIdentifier;
import xyz.jpenilla.squaremap.api.marker.Marker;
import xyz.jpenilla.squaremap.api.marker.MarkerOptions;

final class SquaremapProbe {
    private static final Key LAYER = Key.of("ve_init08_synthetic");

    private SquaremapProbe() {}

    static int apply(CommandSourceStack source, String operation) {
        var dimension = WorldIdentifier.parse(source.getLevel().dimension().location().toString());
        var world = SquaremapProvider.get().getWorldIfEnabled(dimension);
        if (world.isEmpty()) {
            source.sendFailure(Component.literal("This dimension is not enabled in squaremap."));
            return 0;
        }
        var registry = world.orElseThrow().layerRegistry();
        if (operation.equals("clear")) {
            if (registry.hasEntry(LAYER)) {
                registry.unregister(LAYER);
            }
        } else {
            double shift = operation.equals("move") ? 48 : 0;
            SimpleLayerProvider layer;
            if (registry.hasEntry(LAYER)) {
                if (!(registry.get(LAYER) instanceof SimpleLayerProvider existing)) {
                    source.sendFailure(Component.literal("The synthetic layer key is already in use."));
                    return 0;
                }
                layer = existing;
            } else {
                layer = SimpleLayerProvider.builder("INIT-08 synthetic layer").build();
                layer.addMarker(Key.of("zone"), Marker.polygon(Point.of(0, 0), Point.of(32, 0),
                        Point.of(32, 32), Point.of(0, 32)).markerOptions(MarkerOptions.builder().hoverTooltip("Synthetic area")));
                registry.register(LAYER, layer);
            }
            layer.addMarker(Key.of("poi"), Marker.circle(Point.of(16 + shift, 16), 5)
                    .markerOptions(MarkerOptions.builder().hoverTooltip("Synthetic POI")));
            layer.addMarker(Key.of("line"), Marker.polyline(Point.of(4, 38), Point.of(35, 38), Point.of(48 + shift, 50))
                    .markerOptions(MarkerOptions.builder().hoverTooltip("Synthetic route")));
        }
        source.sendSuccess(() -> Component.literal("INIT-08 synthetic map layer: " + operation), false);
        return Command.SINGLE_SUCCESS;
    }
}
