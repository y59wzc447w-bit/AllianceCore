package ru.alliancegroup.holyfake;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

public final class HolyFakeClient implements ClientModInitializer {
    private static KeyBinding openTab;
    @Override public void onInitializeClient() {
        openTab = KeyBindingHelper.registerKeyBinding(new KeyBinding(
            "key.holyfakeclient.open_tab", GLFW.GLFW_KEY_TAB,
            KeyBinding.Category.create("category.holyfakeclient")));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openTab.wasPressed()) {
                if (client.currentScreen instanceof HolyFakeTabScreen) client.setScreen(null);
                else if (client.player != null) client.setScreen(new HolyFakeTabScreen());
            }
        });
    }
}