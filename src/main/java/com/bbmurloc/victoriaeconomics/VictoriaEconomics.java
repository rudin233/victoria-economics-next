package com.bbmurloc.victoriaeconomics;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.common.Mod;

@Mod(VictoriaEconomics.MOD_ID)
public final class VictoriaEconomics {
    public static final String MOD_ID = "victoria_economics";

    public VictoriaEconomics() {
        LogUtils.getLogger().info("Victoria Economics initialized");
    }
}
