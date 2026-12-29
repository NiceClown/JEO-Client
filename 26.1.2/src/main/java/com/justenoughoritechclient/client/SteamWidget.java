package com.justenoughoritechclient.client;

import com.justenoughoritechclient.network.SteamSnapshot;
import com.justenoughoritechclient.sim.ReactorLayout.Placement;
import com.justenoughoritechclient.steam.SteamPlant;
import com.justenoughoritechclient.steam.SteamLayout;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.gui.widgets.IRecipeWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenPosition;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.joml.Quaternionf;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

import static com.justenoughoritechclient.client.OritechTheme.*;
import static com.justenoughoritechclient.client.SimulatorFrame.*;
import static com.justenoughoritechclient.client.SimulatorWidget.tr;

/** Station designer with an optional external steam supply. No shared state between worlds or recipe pages. */
public final class SteamWidget implements IRecipeWidget {
    private static final int LEFT=12, MID=149, RIGHT=365;
    private final TextViewport text = new TextViewport();
    private final SimulatorFrame frame = new SimulatorFrame(text);
    private final Quaternionf orientation = AssemblyPreview.defaultOrientation();
    private final float scale = displayScale();
    private float zoom = 1;
    private SteamSnapshot snapshot;
    private SteamPlant plant;
    private SteamPlant.Plan plan;
    private SteamLayout layout;
    private boolean station;
    private int pipeCount;
    private List<Placement> model = List.of();
    private boolean powerMode;
    private int selected;
    private int feed;
    private int goal;
    private String typing;
    private final List<Button> controls = new ArrayList<>();
    private static Viewport viewport;
    private static SteamWidget dragging;

    private record Viewport(Screen screen, SteamWidget widget, ScreenRectangle clip,
                            float left, float top, float scaleX, float scaleY) {
        boolean contains(Screen screen, double x, double y) {
            return this.screen == screen && clip != null && scaleX > 0 && scaleY > 0
                    && clip.containsPoint((int) Math.floor(x), (int) Math.floor(y));
        }

        double x(double mouseX) { return (mouseX - left) / scaleX; }
        double y(double mouseY) { return (mouseY - top) / scaleY; }
    }

    private static float displayScale() {
        var window = Minecraft.getInstance().getWindow();
        return Math.min(1f, Math.min(Math.max(1, window.getGuiScaledWidth() - 100) / (float) W,
                Math.max(1, window.getGuiScaledHeight() - 112) / (float) H));
    }

    public static int displayWidth() { return (int) Math.ceil(W * displayScale()); }
    public static int displayHeight() { return (int) Math.ceil(H * displayScale()); }
    @Override public ScreenPosition getPosition() { return new ScreenPosition(0, 0); }

    @Override
    public void drawWidget(GuiGraphicsExtractor graphics, double mouseX, double mouseY) {
        var pose = graphics.pose();
        pose.pushMatrix();
        pose.scale(scale);
        try {
            graphics.enableScissor(0, 0, W, H);
            try {
                viewport = new Viewport(Minecraft.getInstance().screen, this, graphics.peekScissorStack(),
                        pose.m20(), pose.m21(), pose.m00(), pose.m11());
                drawEditor(graphics,mouseX/scale,mouseY/scale);
            } finally {
                graphics.disableScissor();
            }
        } finally {
            pose.popMatrix();
        }
    }

    private record Button(int x, int y, int width, Component label, Component tip, ButtonStyle style, Runnable action) {
        boolean hit(double mx,double my) { return mx>=x && my>=y && mx<x+width && my<y+16; }
    }

    private void sync() {
        var incoming=ClientRuntimeConfig.steam();
        if (incoming==snapshot) return;
        snapshot=incoming;
        plan=null;
        plant=null;
        typing=null;
        controls.clear();
        if (incoming==null || incoming.settings()==null) return;
        plant=new SteamPlant(incoming.settings());
        if (feed==0) feed=plant.fullRate(2);
        if (goal==0) goal=Math.clamp(plant.fromSupply(feed).best().output(),1,Integer.MAX_VALUE);
        var preview = ProjectionController.steamPreview();
        station = snapshot.supply().rate(plant)>0 && (preview==null || preview.station());
        if (preview!=null && station) {
            powerMode=false;
            feed=preview.boilers()*snapshot.supply().rate(plant);
        }
        solve();
        if (preview != null) choose(preview.engines());
    }

    private void solve() {
        plan=station ? plant.station(snapshot.supply(),feed,powerMode ? goal : 0)
                : powerMode ? plant.forPower(goal) : plant.fromSupply(feed);
        choose(plan.best().engines());
    }

    private void choose(int count) {
        selected=Math.clamp(count,1,SteamPlant.MAX_ENGINES);
        int boilers = station ? plant.boilers(plan.row(selected),snapshot.supply()) : 0;
        layout = new SteamLayout(selected,boilers);
        model = layout.placements(Rotation.NONE,Mirror.NONE);
        pipeCount = (int)model.stream().filter(p -> SteamSnapshot.PIPE.equals(SteamLayout.material(p.blockId()))).count();
    }

    SteamLayout currentLayout() {
        return station && !layout.station() ? null : layout;
    }

    boolean restore(SteamLayout saved) {
        if (saved==null || snapshot!=ClientRuntimeConfig.steam()) return false;
        boolean previousMode=station;
        int previousFeed=feed, previousCount=selected;
        boolean previousPower=powerMode;
        station=saved.station();
        if (station) {
            feed=saved.boilers()*snapshot.supply().rate(plant);
            powerMode=false;
        }
        solve();
        choose(saved.engines());
        if (layout.equals(saved)) return true;
        station=previousMode;
        feed=previousFeed;
        powerMode=previousPower;
        solve();
        choose(previousCount);
        return false;
    }

    private void adjust(int by) {
        int value=Math.clamp((long)(powerMode?goal:feed)+by,1,Integer.MAX_VALUE);
        if (powerMode) goal=value;
        else feed=value;
        solve();
    }

    private void commit() {
        if (typing==null) return;
        if (!typing.isEmpty()) {
            int value=Math.clamp(Long.parseLong(typing),1,Integer.MAX_VALUE);
            if (powerMode) goal=value;
            else feed=value;
            solve();
        }
        typing=null;
    }

    private void line(GuiGraphicsExtractor g, int x,int y,int width,Component label,int color) {
        text.line(g,Minecraft.getInstance().font,label,x,y,width,color,false);
    }

    private void note(GuiGraphicsExtractor g, int x,int y,int width,int lines,Component label,int color) {
        text.paragraph(g,Minecraft.getInstance().font,label,x,y,width,lines,color);
    }

    private void button(int x,int y,int w,Component label,Component tip,ButtonStyle style,Runnable action) {
        controls.add(new Button(x,y,w,label,tip,style,action));
    }

    private void adjuster(int y,boolean engines) {
        for (int sign : new int[]{-1,1}) {
            button(sign<0?LEFT:119,y,18,Component.literal(sign<0?"-":"+"),engines?tr("steam.engines_tip"):tr("steam.step"),
                    ButtonStyle.DARK,()->{
                        int amount=sign*step();
                        if (engines) choose(selected+amount);
                        else adjust(amount);
                    });
        }
    }

    private static int step() {
        var mc=Minecraft.getInstance();
        return mc.hasControlDown()?50:mc.hasShiftDown()?10:1;
    }

    private void drawEditor(GuiGraphicsExtractor g, double mx,double my) {
        sync();
        controls.clear();
        var runtime=ClientRuntimeConfig.snapshot();
        var status=snapshot==null || runtime==null ? ClientRuntimeConfig.Compatibility.WAITING
                : plant==null ? ClientRuntimeConfig.Compatibility.INCOMPATIBLE
                : SteamSnapshot.VERIFIED.equals(runtime.oritechVersion()) ? ClientRuntimeConfig.Compatibility.VERIFIED
                : ClientRuntimeConfig.Compatibility.UNVERIFIED;
        frame.header(g,tr("steam.title"),status,tr("steam.unavailable",SteamSnapshot.VERIFIED));
        if (plant==null || runtime==null) {
            note(g,16,55,W-32,6,snapshot==null || runtime==null ? tr("waiting")
                    :tr("steam.unavailable",SteamSnapshot.VERIFIED),TEXT_DARK);
            return;
        }
        if (preview(mx,my)) line(g,344,8,162,tr("steam.rotate"),TEXT_MUTED);
        else line(g,344,8,162,tr("steam.limits",SteamPlant.MAX_ENGINES),TEXT_MUTED);
        var p=plan.row(selected);
        var best=plan.best();
        boolean recommended=selected==best.engines();
        line(g,LEFT,28,126,tr("steam.request"),TEXT_DARK);
        line(g,MID,28,204,layout.station() ? tr("steam.size",layout.width(),layout.length(),layout.height()) : tr("steam.row",selected),TEXT_DARK);
        line(g,RIGHT,28,141,tr("steam.results"),TEXT_DARK);
        subPanel(g,6,39,136,187);
        subPanel(g,144,39,214,187);
        subPanel(g,360,39,150,187);

        button(LEFT,45,61,tr("steam.supply"),tr("steam.supply_tip"),powerMode?ButtonStyle.DARK:ButtonStyle.ORANGE,
                ()->{powerMode=false;solve();});
        button(75,45,62,tr("steam.goal"),tr("steam.goal_tip"),powerMode?ButtonStyle.ORANGE:ButtonStyle.DARK,
                ()->{powerMode=true;solve();});
        line(g,LEFT,68,125,powerMode ? tr("steam.target") : tr(station ? "steam.limit" : "steam.available"),TEXT_DARK);
        adjuster(81,false);
        inset(g,32,81,85,16);
        String value=typing==null ? Integer.toString(powerMode?goal:feed) : typing+"_";
        text.line(g,Minecraft.getInstance().font,Component.literal(value),34,85,81,
                typing==null?TEXT_LIGHT:CYAN_BRIGHT,true);
        line(g,LEFT,106,125,tr("steam.engines"),TEXT_DARK);
        adjuster(119,true);
        text.line(g,Minecraft.getInstance().font,Component.literal(Integer.toString(selected)),33,123,83,TEXT_DARK,true);
        button(LEFT,140,125,tr("steam.auto",best.engines()),tr("steam.auto_tip"),recommended?ButtonStyle.GREEN:ButtonStyle.DARK,
                ()->choose(best.engines()));
        inset(g,LEFT,161,125,38);
        note(g,17,166,115,3,layout.station()
                ? tr("steam.parts",layout.boilers(),p.cores()+layout.boilers(),pipeCount)
                : tr("steam.materials",selected,p.cores()),TEXT_LIGHT);
        if (!station || layout.station()) {
            button(LEFT,204,125,tr("local.ghost"),tr("local.ghost_tip"),ButtonStyle.ORANGE,
                    () -> { if (!station || layout.station()) ProjectionController.beginSteam(layout); });
        } else line(g,LEFT,207,125,tr("steam.no_flow"),STATUS_ALERT_DARK);

        inset(g,MID,45,204,112);
        var port = layout.waterPort(Rotation.NONE,Mirror.NONE);
        var inlet = layout.inlet(model);
        var marker = layout.station() ? new AssemblyPreview.EditArea(port.getX(),port.getZ(),1,1,1)
                : new AssemblyPreview.EditArea(inlet.x(),inlet.z(),1,1,1);
        AssemblyPreview.draw(g,model,layout.width(),layout.height(),layout.length(),-1,null,
                marker,orientation,layout.station() ? zoom*1.16f : zoom,MID+1,46,202,110,false,false);
        if (snapshot.supply().rate(plant)>0) {
            button(MID,158,134,tr(station ? "steam.full_mode":"steam.row_mode"),tr("steam.switch_mode"),
                    ButtonStyle.DARK,()->{station=!station;solve();});
        } else line(g,MID,162,134,tr("steam.row_only"),STATUS_WARN);
        button(MID+136,158,68,tr("blueprint_library_btn"),tr("control.blueprint_library"),ButtonStyle.DARK,()->{
            var mc = Minecraft.getInstance();
            mc.setScreen(new BlueprintLibraryScreen(mc.screen, this));
        });
        line(g,MID,176,204,tr("steam.pressure",Math.round(p.fill(snapshot.settings()))),TEXT_DARK);
        progressBar(g,MID,188,204,6,p.pressure()/(float)snapshot.settings().tank(),CYAN_DEEP);
        note(g,MID,200,204,2,tr(station ? "steam.full_guide":"steam.guide"),TEXT_DARK_MUTED);

        inset(g,RIGHT,45,140,49);
        line(g,370,51,130,tr("steam.delivered"),TEXT_MUTED);
        line(g,370,64,130,Component.literal(p.output()+" RF/t"),p.output()==0?STATUS_ALERT:STATUS_OK);
        line(g,370,78,130,tr("steam.yield",Math.round(p.efficiency()*100)),CYAN_BRIGHT);
        line(g,RIGHT,101,140,tr("steam.used",p.steam()),TEXT_DARK);
        line(g,RIGHT,115,140,tr("steam.return",p.water()),TEXT_DARK);
        line(g,RIGHT,129,140,tr("steam.fresh",p.makeup()),TEXT_DARK);
        int boiler=plant.boilerPower(p.steam());
        line(g,RIGHT,143,140,station ? tr("steam.boilers",layout.boilers(),snapshot.supply().rate(plant)) : boiler<0 ? tr("steam.no_boiler"):tr("steam.boiler",boiler),TEXT_DARK);
        inset(g,RIGHT,158,140,62);
        Component advice;
        int color=STATUS_WARN;
        if (station && p.output()==0) advice=tr("steam.low_feed",snapshot.supply().rate(plant));
        else if (p.output()==0) advice=tr("steam.no_flow");
        else if (powerMode && p.output()<goal) advice=tr("steam.short",goal-p.output());
        else if (p.capped()) advice=tr("steam.capped",p.generated());
        else if (!recommended && powerMode) advice=tr("steam.best_feed",best.engines(),best.steam());
        else if (!recommended && best.output()>p.output()) advice=tr("steam.better",best.engines(),best.output()-p.output());
        else if (recommended && !powerMode && selected>4 && plan.row(1).output()>=p.output()*0.9)
            advice=tr("steam.compact",plan.row(1).output(),p.output()-plan.row(1).output());
        else if (station && (long)layout.boilers()*snapshot.supply().rate(plant)>p.steam())
            advice=tr("steam.surplus",layout.boilers()*snapshot.supply().rate(plant)-p.steam());
        else if (station && !powerMode && p.steam()<feed) {
            advice=tr("steam.remaining",feed-p.steam());
            color=TEXT_LIGHT;
        } else if (!powerMode && p.steam()<feed) advice=tr("steam.extra",feed-p.steam());
        else {
            advice=powerMode ? tr("steam.met") : tr("steam.steady");
            color=TEXT_LIGHT;
        }
        note(g,370,164,130,5,advice,color);
        for (var b : controls) {
            OritechTheme.button(g,b.x,b.y,b.width,16,b.style,b.hit(mx,my),true);
            text.line(g,Minecraft.getInstance().font,b.label,b.x+2,b.y+4,b.width-4,buttonTextColor(b.style,true),true);
        }
    }

    private static boolean input(double x,double y) { return x>=32 && x<117 && y>=81 && y<97; }
    private static boolean preview(double x,double y) { return x>=MID && x<MID+204 && y>=45 && y<157; }

    @Override public void getTooltip(ITooltipBuilder tooltip,double mx,double my) {
        double x=mx/scale,y=my/scale;
        if (x>=170 && x<342 && y>=2 && y<22 && !Minecraft.getInstance().hasSingleplayerServer()) {
            tooltip.add(tr("local.config_tip"));
        }
        if (plant==null) return;
        if (input(x,y)) tooltip.add(tr("steam.type"));
        else if (x>=RIGHT && y>=45 && y<158) {
            tooltip.add(tr("steam.rates"));
            tooltip.add(station ? tr("steam.capacity",snapshot.supply().capacity()) : tr("steam.boiler_tip"));
        } else for (var b:controls) if (b.hit(x,y)) tooltip.add(b.tip);
    }

    boolean click(double x,double y,int button) {
        if (plant==null || snapshot!=ClientRuntimeConfig.steam()) return false;
        if (input(x,y) && button==0) {
            typing="";
            return true;
        }
        commit();
        if (preview(x,y)) {
            if (button==0) dragging=this;
            if (button==1) {
                orientation.set(AssemblyPreview.defaultOrientation());
                zoom=1;
            }
            return true;
        }
        if (button==0) for (var b : controls) {
            if (b.hit(x,y)) {
                b.action.run();
                return true;
            }
        }
        return false;
    }

    static void clearViewport(ScreenEvent.Render.Pre event) {
        if (viewport==null || event.getScreen()!=viewport.screen) dragging=null;
        viewport=null;
    }

    static void handlePress(ScreenEvent.MouseButtonPressed.Pre event) {
        var v=viewport;
        if (v==null || v.screen!=event.getScreen()) return;
        if (!v.contains(event.getScreen(),event.getMouseX(),event.getMouseY())) {
            v.widget.typing=null;
            return;
        }
        if (v.widget.click(v.x(event.getMouseX()),v.y(event.getMouseY()),event.getButton())) event.setCanceled(true);
    }

    static void handleDrag(ScreenEvent.MouseDragged.Pre event) {
        if (dragging!=null && viewport!=null && viewport.widget==dragging &&
                viewport.screen==event.getScreen() && event.getMouseButton()==0) {
            AssemblyPreview.orbit(dragging.orientation,event.getDragX(),event.getDragY());
            event.setCanceled(true);
        }
    }

    static void handleRelease(ScreenEvent.MouseButtonReleased.Pre event) {
        if (event.getButton()==0 && dragging!=null) {
            if (viewport!=null && viewport.screen==event.getScreen()) event.setCanceled(true);
            dragging=null;
        }
    }

    static void handleScroll(ScreenEvent.MouseScrolled.Pre event) {
        var v=viewport;
        if (v==null || v.widget.plant==null || !v.contains(event.getScreen(),event.getMouseX(),event.getMouseY())) return;
        double x=v.x(event.getMouseX()), y=v.y(event.getMouseY());
        var w=v.widget;
        int dir=(int)Math.signum(event.getScrollDeltaY());
        if (preview(x,y)) w.zoom=AssemblyPreview.clampZoom(w.zoom*(dir>0?1.12f:1/1.12f));
        else if (x>=LEFT && x<137 && y>=81 && y<97) { w.commit(); w.adjust(dir*step()); }
        else if (x>=LEFT && x<137 && y>=119 && y<135) w.choose(w.selected+dir*step());
        else return;
        event.setCanceled(true);
    }

    static void handleKey(ScreenEvent.KeyPressed.Pre event) {
        var v=viewport;
        if (v==null || v.screen!=event.getScreen() || v.widget.typing==null) return;
        if (event.getScreen().getFocused() instanceof net.minecraft.client.gui.components.EditBox) {
            v.widget.typing=null;
            return;
        }
        if (v.widget.key(event.getKeyEvent().key())) event.setCanceled(true);
    }

    boolean key(int key) {
        if (typing==null) return false;
        if (key==GLFW.GLFW_KEY_ESCAPE) typing=null;
        else if (key==GLFW.GLFW_KEY_ENTER || key==GLFW.GLFW_KEY_KP_ENTER) commit();
        else if (key==GLFW.GLFW_KEY_BACKSPACE) typing=typing.substring(0,Math.max(0,typing.length()-1));
        else {
            int digit=key>=GLFW.GLFW_KEY_KP_0 ? key-GLFW.GLFW_KEY_KP_0 : key-GLFW.GLFW_KEY_0;
            if (digit<0 || digit>9) return false;
            if (typing.length()<10) typing+=digit;
        }
        return true;
    }

    @Override public void tick() {}
}
