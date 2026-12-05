package com.example.cpscounter;

import io.netty.channel.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.network.play.client.C0APacketAnimation;
import net.minecraft.util.ChatComponentText;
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
import net.minecraftforge.fml.common.network.FMLNetworkEvent;
import org.lwjgl.input.Keyboard;

import java.util.concurrent.ConcurrentLinkedQueue;

@Mod(modid = "cpscounter", name = "CPS Counter", version = "1.1",
     clientSideOnly = true, acceptedMinecraftVersions = "[1.8.9]")
public class CpsCounter {

    private static final ConcurrentLinkedQueue<Long> clicks = new ConcurrentLinkedQueue<Long>();
    private static int peak = 0;
    private static boolean enabled = true;
    private static KeyBinding toggleKey;

    @EventHandler
    public void init(FMLInitializationEvent e) {
        MinecraftForge.EVENT_BUS.register(this);
        FMLCommonHandler.instance().bus().register(this);

        toggleKey = new KeyBinding("Ligar/desligar CPS", Keyboard.KEY_K, "CPS Counter");
        ClientRegistry.registerKeyBinding(toggleKey);

        ClientCommandHandler.instance.registerCommand(new CommandBase() {
            public String getCommandName() { return "cps"; }
            public String getCommandUsage(ICommandSender s) { return "/cps [on|off]"; }
            public int getRequiredPermissionLevel() { return 0; }
            public boolean canCommandSenderUseCommand(ICommandSender s) { return true; }
            public void processCommand(ICommandSender s, String[] args) {
                if (args.length > 0 && args[0].equalsIgnoreCase("on")) enabled = true;
                else if (args.length > 0 && args[0].equalsIgnoreCase("off")) enabled = false;
                else enabled = !enabled;
                s.addChatMessage(new ChatComponentText("\u00a7bCPS: " + (enabled ? "\u00a7aligado" : "\u00a7cdesligado")));
            }
        });
    }

    @SubscribeEvent
    public void onKey(InputEvent.KeyInputEvent e) {
        if (toggleKey.isPressed()) {
            enabled = !enabled;
            if (Minecraft.getMinecraft().thePlayer != null) {
                Minecraft.getMinecraft().thePlayer.addChatMessage(
                    new ChatComponentText("\u00a7bCPS: " + (enabled ? "\u00a7aligado" : "\u00a7cdesligado")));
            }
        }
    }

    @SubscribeEvent
    public void onConnect(FMLNetworkEvent.ClientConnectedToServerEvent e) {
        ChannelPipeline p = e.manager.channel().pipeline();
        if (p.get("cps_counter") == null) {
            p.addBefore("packet_handler", "cps_counter", new ChannelOutboundHandlerAdapter() {
                @Override
                public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
                    if (msg instanceof C0APacketAnimation) clicks.add(System.currentTimeMillis());
                    super.write(ctx, msg, promise);
                }
            });
        }
    }

    @SubscribeEvent
    public void onDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent e) {
        clicks.clear();
        peak = 0;
    }

    @SubscribeEvent
    public void onRender(RenderGameOverlayEvent.Text e) {
        long now = System.currentTimeMillis();
        Long first;
        while ((first = clicks.peek()) != null && now - first > 1000) clicks.poll();
        int cps = clicks.size();
        if (cps > peak) peak = cps;
        if (!enabled) return;
        Minecraft.getMinecraft().fontRendererObj.drawStringWithShadow(
            "CPS: " + cps + " (pico: " + peak + ")", 5, 5, 0xFFFFFF);
    }
}
