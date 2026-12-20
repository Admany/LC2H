package org.admany.lc2h.neoforge.client.gui;

import net.minecraft.client.Minecraft;

public final class Lc2hGuiCompat {
    private Lc2hGuiCompat() {
    }

    public static int mouseX() {
        Minecraft minecraft = Minecraft.getInstance();
        return (int) minecraft.mouseHandler.getScaledXPos(minecraft.getWindow());
    }

    public static int mouseY() {
        Minecraft minecraft = Minecraft.getInstance();
        return (int) minecraft.mouseHandler.getScaledYPos(minecraft.getWindow());
    }

    public static float partialTick() {
        return Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
    }
}