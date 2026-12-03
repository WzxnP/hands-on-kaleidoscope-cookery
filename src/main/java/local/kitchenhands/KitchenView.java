package local.kitchenhands;

import com.pockyl.diegesis.api.client.DiegesisClient;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

final class KitchenView {
    private static final KeyMapping SWITCH = new KeyMapping("key.kitchenhands.view", GLFW.GLFW_KEY_F8, "key.categories.gameplay");
    static final KeyMapping BOARD_MODE = new KeyMapping("key.kitchenhands.board_mode", GLFW.GLFW_KEY_B, "key.categories.gameplay");
    private static final ModConfigSpec.Builder SETTINGS = new ModConfigSpec.Builder();
    private static final ModConfigSpec.BooleanValue CLOSE_UP = SETTINGS.define("closeUpOnUse", true);
    private static final ModConfigSpec CONFIG = SETTINGS.build();
    private static boolean boardKeyDown;

    static void register(IEventBus bus, ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, CONFIG);
        bus.addListener((RegisterKeyMappingsEvent event) -> {
            event.register(SWITCH);
            event.register(BOARD_MODE);
        });
        NeoForge.EVENT_BUS.addListener(KitchenView::worldKey);
        NeoForge.EVENT_BUS.addListener(KitchenView::stationKey);
        NeoForge.EVENT_BUS.addListener((ScreenEvent.KeyReleased.Pre event) -> {
            if (BOARD_MODE.matches(event.getKeyCode(), event.getScanCode())) boardKeyDown = false;
        });
    }

    static boolean enabled() {
        return CLOSE_UP.get();
    }

    private static void worldKey(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        PanStirring.tickRestingPans();
        if (mc.screen == null || !DiegesisClient.isStationScreen(mc.screen)) boardKeyDown = false;
        while (SWITCH.consumeClick()) {
            if (mc.screen == null && mc.player != null) toggle();
        }
    }

    private static void stationKey(ScreenEvent.KeyPressed.Pre event) {
        if (!DiegesisClient.isStationScreen(event.getScreen())) return;
        var view = DiegesisClient.focusedStation().filter(s -> KitchenHands.ID.equals(s.type().id().getNamespace())).orElse(null);
        if (view == null) return;
        if (BOARD_MODE.matches(event.getKeyCode(), event.getScanCode()) && view.type().id().getPath().equals(KitchenHands.Station.BOARD.path)
                && !com.pockyl.diegesis.api.client.book.Book.typing()) {
            event.setCanceled(true);
            if (!boardKeyDown) BoardAssembly.toggle(view);
            boardKeyDown = true;
            return;
        }
        if (!SWITCH.matches(event.getKeyCode(), event.getScanCode())) return;
        event.setCanceled(true);
        event.getScreen().onClose();
        toggle();
    }

    private static void toggle() {
        boolean value = !enabled();
        CLOSE_UP.set(value);
        CLOSE_UP.save();
        var player = Minecraft.getInstance().player;
        if (player != null) {
            player.displayClientMessage(Component.translatable(value ? "kitchenhands.view.on" : "kitchenhands.view.off"), true);
        }
    }

    private KitchenView() {}
}
