package com.example.cpscounter;

import io.netty.channel.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.client.C0APacketAnimation;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.MovingObjectPosition;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.Mod.EventHandler;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;
import org.lwjgl.input.Keyboard;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Properties;
import java.util.concurrent.ConcurrentLinkedQueue;

@Mod(modid = "cpscounter", name = "CPS Counter", version = "1.5",
     clientSideOnly = true, acceptedMinecraftVersions = "[1.8.9]")
public class CpsCounter {

    private static final ConcurrentLinkedQueue<Long> leftClicks = new ConcurrentLinkedQueue<Long>();
    private static final ConcurrentLinkedQueue<Long> rightClicks = new ConcurrentLinkedQueue<Long>();
    private static volatile long lastRightNano = 0L;
    private static volatile long lastMiningNano = 0L;

    private static int curL = 0, curR = 0;

    private static boolean enabled = true;
    private static boolean background = true;
    private static boolean openMoveScreen = false;
    private static int hudX = 5, hudY = 5;
    private static KeyBinding toggleKey;

    // ---------- configuracao ----------

    private static File cfgFile() {
        return new File(Minecraft.getMinecraft().mcDataDir, "config/cpscounter.properties");
    }

    private static void loadConfig() {
        try {
            File f = cfgFile();
            if (!f.exists()) return;
            Properties p = new Properties();
            FileInputStream in = new FileInputStream(f);
            try { p.load(in); } finally { in.close(); }
            hudX = Integer.parseInt(p.getProperty("x", "5"));
            hudY = Integer.parseInt(p.getProperty("y", "5"));
            enabled = Boolean.parseBoolean(p.getProperty("enabled", "true"));
            background = Boolean.parseBoolean(p.getProperty("background", "true"));
        } catch (Exception ignored) { }
    }

    private static void saveConfig() {
        try {
            File f = cfgFile();
            f.getParentFile().mkdirs();
            Properties p = new Properties();
            p.setProperty("x", String.valueOf(hudX));
            p.setProperty("y", String.valueOf(hudY));
            p.setProperty("enabled", String.valueOf(enabled));
            p.setProperty("background", String.valueOf(background));
            FileOutputStream out = new FileOutputStream(f);
            try { p.store(out, "CPS Counter"); } finally { out.close(); }
        } catch (Exception ignored) { }
    }

    // ---------- contagem ----------

    private static int prune(ConcurrentLinkedQueue<Long> q, long now) {
        Long first;
        while ((first = q.peek()) != null && now - first > 1000) q.poll();
        return q.size();
    }

    private static void update() {
        long now = System.currentTimeMillis();
        curL = prune(leftClicks, now);
        curR = prune(rightClicks, now);
    }

    // true se o jogador esta quebrando bloco agora
    private static boolean miningNow() {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.playerController != null && mc.playerController.getIsHittingBlock()) return true;
            MovingObjectPosition mop = mc.objectMouseOver;
            return mc.gameSettings.keyBindAttack.isKeyDown()
                    && mop != null
                    && mop.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean isMiningBlock() {
        if (miningNow()) {
            lastMiningNano = System.nanoTime();
            return true;
        }
        // pequena folga: o pacote pode ser enviado logo depois do jogo parar de quebrar
        return System.nanoTime() - lastMiningNano < 100000000L;
    }

    private static String text() {
        return "[" + curL + " | " + curR + "] CPS";
    }

    private static int boxW() {
        return Minecraft.getMinecraft().fontRendererObj.getStringWidth(text());
    }

    private static void drawHud(int x, int y, boolean forceBg) {
        Minecraft mc = Minecraft.getMinecraft();
        if (background || forceBg) {
            Gui.drawRect(x - 2, y - 2, x + boxW() + 2, y + 10, 0x90000000);
        }
        mc.fontRendererObj.drawStringWithShadow(text(), x, y, 0xFFFFFF);
    }

    private static void msg(String text) {
        if (Minecraft.getMinecraft().thePlayer != null) {
            Minecraft.getMinecraft().thePlayer.addChatMessage(new ChatComponentText(text));
        }
    }

    private static String estado() {
        return "\u00a7bCPS: " + (enabled ? "\u00a7aligado" : "\u00a7cdesligado");
    }

    // ---------- inicializacao ----------

    @EventHandler
    public void init(FMLInitializationEvent e) {
        MinecraftForge.EVENT_BUS.register(this);
        FMLCommonHandler.instance().bus().register(this);
        loadConfig();

        toggleKey = new KeyBinding("Ligar/desligar CPS", Keyboard.KEY_K, "CPS Counter");
        ClientRegistry.registerKeyBinding(toggleKey);

        ClientCommandHandler.instance.registerCommand(new CommandBase() {
            public String getCommandName() { return "cps"; }
            public String getCommandUsage(ICommandSender s) { return "/cps [on|off|bg|move|reset]"; }
            public int getRequiredPermissionLevel() { return 0; }
            public boolean canCommandSenderUseCommand(ICommandSender s) { return true; }
            public void processCommand(ICommandSender s, String[] args) {
                String a = args.length > 0 ? args[0].toLowerCase() : "";
                if (a.equals("on")) {
                    enabled = true; saveConfig(); s.addChatMessage(new ChatComponentText(estado()));
                } else if (a.equals("off")) {
                    enabled = false; saveConfig(); s.addChatMessage(new ChatComponentText(estado()));
                } else if (a.equals("bg")) {
                    background = !background; saveConfig();
                    s.addChatMessage(new ChatComponentText("\u00a7bCPS fundo: " + (background ? "\u00a7aligado" : "\u00a7cdesligado")));
                } else if (a.equals("move")) {
                    enabled = true;
                    openMoveScreen = true;
                } else if (a.equals("reset")) {
                    hudX = 5; hudY = 5; background = true; saveConfig();
                    s.addChatMessage(new ChatComponentText("\u00a7bCPS: \u00a7aposicao e fundo resetados"));
                } else {
                    enabled = !enabled; saveConfig(); s.addChatMessage(new ChatComponentText(estado()));
                }
            }
        });
    }

    @SubscribeEvent
    public void onKey(InputEvent.KeyInputEvent e) {
        if (toggleKey.isPressed()) {
            enabled = !enabled;
            saveConfig();
            msg(estado());
        }
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent e) {
        // mantem o registro de "quebrando bloco" atualizado a cada tick
        if (miningNow()) lastMiningNano = System.nanoTime();

        if (e.phase == TickEvent.Phase.END && openMoveScreen) {
            openMoveScreen = false;
            Minecraft.getMinecraft().displayGuiScreen(new MoveScreen());
        }
    }

    @SubscribeEvent
    public void onConnect(FMLNetworkEvent.ClientConnectedToServerEvent e) {
        ChannelPipeline p = e.manager.channel().pipeline();
        if (p.get("cps_counter") == null) {
            p.addBefore("packet_handler", "cps_counter", new ChannelOutboundHandlerAdapter() {
                @Override
                public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
                    if (msg instanceof C08PacketPlayerBlockPlacement) {
                        rightClicks.add(System.currentTimeMillis());
                        lastRightNano = System.nanoTime();
                    } else if (msg instanceof C0APacketAnimation) {
                        // ignora swing de colocar bloco e swing de quebrar bloco
                        if (System.nanoTime() - lastRightNano > 10000000L && !isMiningBlock()) {
                            leftClicks.add(System.currentTimeMillis());
                        }
                    }
                    super.write(ctx, msg, promise);
                }
            });
        }
    }

    @SubscribeEvent
    public void onDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent e) {
        leftClicks.clear();
        rightClicks.clear();
    }

    @SubscribeEvent
    public void onRender(RenderGameOverlayEvent.Text e) {
        update();
        if (!enabled) return;
        if (Minecraft.getMinecraft().currentScreen instanceof MoveScreen) return;
        drawHud(hudX, hudY, false);
    }

    // ---------- tela para arrastar o contador ----------

    public static class MoveScreen extends GuiScreen {
        private boolean dragging = false;
        private int offX, offY;

        @Override
        public boolean doesGuiPauseGame() { return false; }

        @Override
        public void drawScreen(int mouseX, int mouseY, float partialTicks) {
            update();
            drawHud(hudX, hudY, true);
            String hint = "Arraste o contador com o mouse. ESC para salvar.";
            drawCenteredString(fontRendererObj, hint, width / 2, height / 2, 0xFFFF55);
            super.drawScreen(mouseX, mouseY, partialTicks);
        }

        @Override
        protected void mouseClicked(int mouseX, int mouseY, int button) throws IOException {
            if (button == 0
                    && mouseX >= hudX - 2 && mouseX <= hudX + boxW() + 2
                    && mouseY >= hudY - 2 && mouseY <= hudY + 10) {
                dragging = true;
                offX = mouseX - hudX;
                offY = mouseY - hudY;
            }
            super.mouseClicked(mouseX, mouseY, button);
        }

        @Override
        protected void mouseClickMove(int mouseX, int mouseY, int button, long timeSinceLastClick) {
            if (dragging) {
                hudX = Math.max(0, Math.min(width - boxW(), mouseX - offX));
                hudY = Math.max(0, Math.min(height - 10, mouseY - offY));
            }
        }

        @Override
        protected void mouseReleased(int mouseX, int mouseY, int state) {
            dragging = false;
            super.mouseReleased(mouseX, mouseY, state);
        }

        @Override
        public void onGuiClosed() {
            saveConfig();
        }
    }
}
