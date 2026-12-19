package com.bbmurloc.victoriaeconomics.server;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PrototypeCommandsTest {
    @Test void offlinePrototypeRequiresExplicitLoopbackAndWhitelist() {
        assertThat(PrototypeCommands.allowsLocalSession("127.0.0.1", true)).isTrue();
        assertThat(PrototypeCommands.allowsLocalSession("::1", true)).isTrue();
        assertThat(PrototypeCommands.allowsLocalSession("127.0.0.1", false)).isFalse();
        for (String bind : new String[]{"", "0.0.0.0", "::", "192.168.1.2", "127.0.0.1.example.org"}) {
            assertThat(PrototypeCommands.allowsLocalSession(bind, true)).as(bind).isFalse();
        }
    }

    @Test void registersTheWholePlayablePathWithoutStartingMinecraft() {
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        PrototypeCommands.register(dispatcher);
        var root = dispatcher.getRoot().getChild("vep");
        for (String path : new String[]{"ui", "init", "invite name", "join", "status", "farm start", "farm stop",
                "farm show", "farm price amount", "bakery buy amount ticket", "bakery limit amount",
                "bakery start", "bakery stop", "bakery raise", "bakery invest", "bakery show",
                "bakery dividend amount ticket"}) {
            var node = root;
            for (String step : path.split(" ")) node = node.getChild(step);
            assertThat(node.getCommand()).as(path).isNotNull();
        }
        assertThat(root.getChild("farm").getChild("buy")).isNull();
    }
}
