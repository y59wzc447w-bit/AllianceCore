package ru.alliancegroup.holyfake;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.world.GameMode;
import net.minecraft.client.network.PlayerListEntry;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class HolyFakeTabScreen extends Screen {
    public HolyFakeTabScreen() { super(Text.literal("HolyFake — AllianceGroup")); }
    @Override public boolean shouldPause() { return false; }
    @Override public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        MinecraftClient mc = MinecraftClient.getInstance();
        int panelW = Math.min(width - 36, 720), panelH = Math.min(height - 40, 390);
        int left = (width-panelW)/2, top=(height-panelH)/2;
        ctx.fill(0,0,width,height,0x99050918);
        ctx.fill(left,top,left+panelW,top+panelH,0xE8171B35);
        ctx.fill(left,top,left+panelW,top+3,0xFF8A65FF);
        ctx.drawCenteredText(textRenderer, Text.literal("✦ HOLYFAKE  •  ALIANСE GROUP").withColor(0xB9A5FF), width/2, top+12, 0xFFFFFFFF);
        int online = mc.getNetworkHandler()==null ? 0 : mc.getNetworkHandler().getPlayerList().size();
        ctx.drawCenteredText(textRenderer, Text.literal("ONLINE: "+online).withColor(0x70E8FF), width/2, top+31, 0xFFFFFFFF);
        List<PlayerListEntry> players = new ArrayList<>();
        if(mc.getNetworkHandler()!=null) players.addAll(mc.getNetworkHandler().getPlayerList());
        players.sort(Comparator.comparing(e->e.get profileName(), String.CASE_INSENSITIVE_ORDER));
        int cols=4, gap=8, cardW=(panelW-32-gap*(cols-1))/cols, cardH=42;
        int startY=top+56;
        for(int i=0;i<Math.min(players.size(),32);i++){
            int col=i%cols,row=i/cols;
            int x=left+16+col*(cardW+gap), y=startY+row*(cardH+7);
            ctx.fill(x,y,x+cardW,y+cardH,0xAA282F52);
            ctx.fill(x,y,x+3,y+cardH,0xFF7E6BFF);
            String name=players.get(i).get profileName();
            ctx.drawText(textRenderer,Text.literal(name),x+10,y+8,0xFFFFFFFF,false);
            ctx.drawText(textRenderer,Text.literal("● ONLINE").withColor(0x68E6B1),x+10,y+23,0xFF68E6B1,false);
        }
        if(players.isEmpty()) ctx.drawCenteredText(textRenderer,Text.literal("Пока никого нет"),width/2,top+100,0xFFCCCCCC);
        ctx.drawCenteredText(textRenderer,Text.literal("TAB / ESC — закрыть").withColor(0x999FBF),width/2,top+panelH-18,0xFFFFFFFF);
    }
    @Override public boolean keyPressed(int keyCode,int scanCode,int modifiers) {
        if(keyCode==org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE || keyCode==org.lwjgl.glfw.GLFW.GLFW_KEY_TAB){ close(); return true; }
        return super.keyPressed(keyCode,scanCode,modifiers);
    }
    private void close(){ MinecraftClient.getInstance().setScreen(null); }
}