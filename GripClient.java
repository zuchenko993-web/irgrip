package com.example.irgrip;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.debug.DebugRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * Режим зацепа. Управление:
 *  G            - включить/выключить режим
 *  ЛКМ (держать) - тянуть левую руку,  A - схватить левой (держать, чтобы висеть)
 *  ПКМ (держать) - тянуть правую руку, D - схватить правой (держать, чтобы висеть)
 */
@Mod.EventBusSubscriber(modid = IRGrip.MODID, value = Dist.CLIENT)
public final class GripClient {

    public static final KeyMapping TOGGLE =
            new KeyMapping("key.irgrip.toggle", InputConstants.KEY_G, "key.categories.irgrip");
    public static final KeyMapping DEBUG_KEY =
            new KeyMapping("key.irgrip.debug", GLFW.GLFW_KEY_UNKNOWN, "key.categories.irgrip");

    // ---------------------------------------------------------------- state

    static final class Hand {
        final boolean right;
        boolean mouse, key, prevKey, gripped;
        Vec3 grabLocal;               // точка хвата в локальных координатах вагона
        float ext, prevExt;           // 0..1 вытянутость руки (для анимации)
        Hand(boolean right) { this.right = right; }
    }

    static final Hand LEFT = new Hand(false);
    static final Hand RIGHT = new Hand(true);
    static final Hand[] HANDS = {LEFT, RIGHT};

    static boolean gripMode;
    static boolean debugOn;
    static Entity stock;              // вагон, за который держимся
    static Vec3 playerLocal;          // позиция игрока в локальных координатах вагона
    static Vec3 lastStockPos;
    static Vec3 stockVel = Vec3.ZERO; // блоков/тик
    static int tickCount;
    static double prevY;
    static String debugLine = "";

    private GripClient() {}

    static boolean anyGripped() { return LEFT.gripped || RIGHT.gripped; }

    // ---------------------------------------------------------- stock utils

    static boolean isStock(Entity e) {
        if (e instanceof Player) return false;
        ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
        if (id != null && id.getNamespace().equals("immersiverailroading")) return true;
        return e.getClass().getName().startsWith("cam72cam.");
    }

    static float ang(Entity s) {
        float a = (float) Math.toRadians(s.getYRot());
        return GripConfig.INVERT_YAW.get() ? -a : a;
    }

    static float angI(Entity s, float pt) {
        float a = (float) Math.toRadians(Mth.lerp(pt, s.yRotO, s.getYRot()));
        return GripConfig.INVERT_YAW.get() ? -a : a;
    }

    static Vec3 posI(Entity s, float pt) {
        return new Vec3(Mth.lerp(pt, s.xo, s.getX()), Mth.lerp(pt, s.yo, s.getY()), Mth.lerp(pt, s.zo, s.getZ()));
    }

    static Vec3 toLocal(Entity s, Vec3 w) { return w.subtract(s.position()).yRot(ang(s)); }

    static Vec3 toWorld(Entity s, Vec3 l) { return l.yRot(-ang(s)).add(s.position()); }

    static Vec3 toWorldI(Entity s, Vec3 l, float pt) { return l.yRot(-angI(s, pt)).add(posI(s, pt)); }

    /** Бокс для выбора точки хвата. rotated=false: обычный мировой AABB (сдвинутый к позиции сущности). */
    static final class Shape {
        final AABB box; final boolean rotated;
        Shape(AABB b, boolean r) { box = b; rotated = r; }
    }

    static Shape shape(Entity s) {
        AABB bb = s.getBoundingBox();
        if (Math.max(bb.getXsize(), bb.getZsize()) >= 4.0) {
            return new Shape(bb.move(s.position().reverse()).inflate(0.4), false);
        }
        double hl = GripConfig.FALLBACK_HALF_LENGTH.get();
        double hw = GripConfig.FALLBACK_HALF_WIDTH.get();
        double h = GripConfig.FALLBACK_HEIGHT.get();
        AABB b = GripConfig.FALLBACK_LENGTH_ALONG_X.get()
                ? new AABB(-hl, 0, -hw, hl, h, hw)
                : new AABB(-hw, 0, -hl, hw, h, hl);
        return new Shape(b, true);
    }

    static Vec3 toShape(Entity s, Shape sh, Vec3 w) {
        Vec3 r = w.subtract(s.position());
        return sh.rotated ? r.yRot(ang(s)) : r;
    }

    static Vec3 fromShape(Entity s, Shape sh, Vec3 p) {
        return (sh.rotated ? p.yRot(-ang(s)) : p).add(s.position());
    }

    static List<Entity> nearbyStocks(Player p) {
        return p.level().getEntities(p, p.getBoundingBox().inflate(48.0), GripClient::isStock);
    }

    static final class Grab {
        final Entity e; final Vec3 world; final double dist;
        Grab(Entity e, Vec3 w, double d) { this.e = e; world = w; dist = d; }
    }

    /** Куда сейчас дотянется рука по взгляду. */
    static Grab pick(Player p, Vec3 eye, Vec3 look) {
        double reach = GripConfig.REACH.get();
        Vec3 end = eye.add(look.scale(reach));
        Grab best = null;
        for (Entity e : nearbyStocks(p)) {
            Shape sh = shape(e);
            var hit = sh.box.clip(toShape(e, sh, eye), toShape(e, sh, end));
            if (hit.isPresent()) {
                Vec3 w = fromShape(e, sh, hit.get());
                double d = eye.distanceTo(w);
                if (best == null || d < best.dist) best = new Grab(e, w, d);
            }
        }
        if (best == null && GripConfig.LENIENT.get()) {
            for (Entity e : nearbyStocks(p)) {
                Shape sh = shape(e);
                Vec3 le = toShape(e, sh, eye);
                AABB b = sh.box;
                Vec3 c = new Vec3(Mth.clamp(le.x, b.minX, b.maxX), Mth.clamp(le.y, b.minY, b.maxY),
                        Mth.clamp(le.z, b.minZ, b.maxZ));
                double d = le.distanceTo(c);
                if (d <= reach * 0.85 && (best == null || d < best.dist)) {
                    best = new Grab(e, fromShape(e, sh, c), d);
                }
            }
        }
        return best;
    }

    // ----------------------------------------------------------- tick logic

    static boolean down(long w, int glfwKey) { return GLFW.glfwGetKey(w, glfwKey) == GLFW.GLFW_PRESS; }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent e) {
        Minecraft mc = Minecraft.getInstance();

        if (e.phase == TickEvent.Phase.START) {
            if (gripMode && mc.player != null) {
                // в режиме зацепа ЛКМ/ПКМ/A/D не должны ломать блоки и ходить боком
                mc.options.keyAttack.setDown(false);
                mc.options.keyUse.setDown(false);
                mc.options.keyLeft.setDown(false);
                mc.options.keyRight.setDown(false);
            }
            return;
        }

        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) { resetAll(); return; }
        tickCount++;

        while (TOGGLE.consumeClick()) {
            gripMode = !gripMode;
            if (!gripMode) releaseAll(p);
            p.displayClientMessage(Component.literal(gripMode
                    ? "Режим зацепа: ВКЛ  (ЛКМ+A левая, ПКМ+D правая)"
                    : "Режим зацепа: ВЫКЛ"), true);
        }
        while (DEBUG_KEY.consumeClick()) debugOn = !debugOn;

        boolean active = gripMode && mc.screen == null && mc.mouseHandler.isMouseGrabbed();
        long w = mc.getWindow().getWindow();
        LEFT.mouse = active && GLFW.glfwGetMouseButton(w, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        RIGHT.mouse = active && GLFW.glfwGetMouseButton(w, GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
        LEFT.key = active && down(w, GLFW.GLFW_KEY_A);
        RIGHT.key = active && down(w, GLFW.GLFW_KEY_D);

        for (Hand h : HANDS) {
            h.prevExt = h.ext;
            boolean reach = h.mouse || h.gripped;
            h.ext += ((reach ? 1f : 0f) - h.ext) * 0.5f;

            boolean edge = h.key && !h.prevKey;
            if (h.gripped && !h.key) releaseHand(p, h);
            if (!h.gripped && h.mouse && edge) tryGrab(p, h);
            h.prevKey = h.key;
        }

        if (anyGripped() && stock != null) {
            if (stock.isRemoved() || !stock.isAlive()) {
                releaseAll(p);
            } else {
                Vec3 sp = stock.position();
                stockVel = lastStockPos == null ? Vec3.ZERO : sp.subtract(lastStockPos);
                lastStockPos = sp;

                double max = GripConfig.MAX_SPEED_KMH.get();
                if (max > 0 && stockVel.horizontalDistance() * 72.0 > max) {
                    releaseAll(p);
                    p.displayClientMessage(Component.literal("Сорвало!"), true);
                } else {
                    Vec3 t = toWorld(stock, playerLocal);
                    double sw = GripConfig.SWAY.get();
                    if (sw > 0) {
                        double k = Math.min(1.0, 0.25 + stockVel.horizontalDistance() * 1.5);
                        t = t.add(Math.sin(tickCount * 0.13) * sw * k,
                                Math.sin(tickCount * 0.17) * sw * 0.6 * k,
                                Math.cos(tickCount * 0.11) * sw * k);
                    }
                    p.setPos(t.x, t.y, t.z);
                    p.setDeltaMovement(Vec3.ZERO);
                    p.fallDistance = 0;
                }
            }
        } else {
            lastStockPos = null;
            antiLift(p, mc);
        }
        prevY = p.getY();

        if (GripConfig.DEBUG.get() || debugOn) {
            if (tickCount % 5 == 0) {
                debugLine = buildDebug(p);
                p.displayClientMessage(Component.literal(debugLine), true);
            }
        }
    }

    static void tryGrab(LocalPlayer p, Hand h) {
        Grab g = pick(p, p.getEyePosition(), p.getLookAngle());
        if (g == null) return;
        if (stock != null && stock != g.e) return;
        if (stock == null) {
            stock = g.e;
            playerLocal = toLocal(stock, p.position());
            lastStockPos = null;
            stockVel = Vec3.ZERO;
        }
        h.gripped = true;
        h.grabLocal = toLocal(g.e, g.world);
    }

    static void releaseHand(LocalPlayer p, Hand h) {
        h.gripped = false;
        h.grabLocal = null;
        if (!anyGripped()) releaseAll(p);
    }

    static void releaseAll(LocalPlayer p) {
        boolean was = stock != null;
        for (Hand h : HANDS) { h.gripped = false; h.grabLocal = null; }
        if (was && p != null) {
            p.setDeltaMovement(stockVel.scale(GripConfig.RELEASE_INERTIA.get()));
        }
        stock = null;
        playerLocal = null;
        lastStockPos = null;
    }

    static void resetAll() {
        gripMode = false;
        for (Hand h : HANDS) { h.gripped = false; h.grabLocal = null; h.ext = h.prevExt = 0; }
        stock = null; playerLocal = null; lastStockPos = null;
    }

    /** Не даёт движущемуся вагону утащить игрока вверх вдоль борта. */
    static void antiLift(LocalPlayer p, Minecraft mc) {
        if (!GripConfig.PREVENT_LIFT.get() || p.isPassenger() || p.getAbilities().flying || p.isSpectator()) return;
        double dy = p.getY() - prevY;
        if (dy <= 0.02 || mc.options.keyJump.isDown()) return;
        for (Entity s : nearbyStocks(p)) {
            double speed = Math.hypot(s.getX() - s.xo, s.getZ() - s.zo);
            if (speed < 0.03) continue;
            Shape sh = shape(s);
            Vec3 l = toShape(s, sh, p.position());
            AABB zone = sh.box.inflate(1.0);
            if (zone.contains(l) && l.y < sh.box.maxY - 0.6) {
                p.setPos(p.getX(), prevY, p.getZ());
                Vec3 dm = p.getDeltaMovement();
                p.setDeltaMovement(dm.x, Math.min(dm.y, 0), dm.z);
                return;
            }
        }
    }

    static String buildDebug(LocalPlayer p) {
        StringBuilder sb = new StringBuilder();
        sb.append("veh=").append(p.getVehicle() == null ? "-" : p.getVehicle().getClass().getSimpleName());
        List<Entity> ss = nearbyStocks(p);
        sb.append(" stocks=").append(ss.size());
        if (!ss.isEmpty()) {
            Entity s = ss.get(0);
            AABB bb = s.getBoundingBox();
            sb.append(String.format(" [%s bb=%.1fx%.1fx%.1f yaw=%.0f]",
                    s.getClass().getSimpleName(), bb.getXsize(), bb.getYsize(), bb.getZsize(), s.getYRot()));
        }
        sb.append(" L=").append(LEFT.gripped ? "grip" : LEFT.mouse ? "reach" : "-");
        sb.append(" R=").append(RIGHT.gripped ? "grip" : RIGHT.mouse ? "reach" : "-");
        return sb.toString();
    }

    // ------------------------------------------------------- input blocking

    @SubscribeEvent
    public static void onInteract(InputEvent.InteractionKeyMappingTriggered e) {
        if (gripMode) { e.setCanceled(true); e.setSwingHand(false); }
    }

    @SubscribeEvent
    public static void onMoveInput(MovementInputUpdateEvent e) {
        if (!gripMode) return;
        var in = e.getInput();
        in.leftImpulse = 0; in.left = false; in.right = false;
        if (anyGripped()) {
            in.forwardImpulse = 0; in.up = false; in.down = false; in.jumping = false;
        }
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent e) {
        if (gripMode) e.setCanceled(true); // ванильную руку прячем, рисуем свои
    }

    // ------------------------------------------------------------ rendering

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || !gripMode) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) return;

        float pt = e.getPartialTick();
        PoseStack ps = e.getPoseStack();
        Vec3 cam = e.getCamera().getPosition();
        MultiBufferSource.BufferSource buf = mc.renderBuffers().bufferSource();

        Vec3 eye = p.getEyePosition(pt);
        Vec3 look = p.getViewVector(pt);
        double yawRad = Math.toRadians(p.getViewYRot(pt));
        Vec3 right = new Vec3(-Math.cos(yawRad), 0, -Math.sin(yawRad));
        Grab aim = pick(p, eye, look);
        double reach = GripConfig.REACH.get();

        for (Hand h : HANDS) {
            float ext = Mth.lerp(pt, h.prevExt, h.ext);
            Vec3 shoulder = eye.add(right.scale(h.right ? 0.30 : -0.30)).add(0, -0.30, 0).add(look.scale(0.10));
            Vec3 end;
            if (h.gripped && stock != null && h.grabLocal != null) {
                end = toWorldI(stock, h.grabLocal, pt);
            } else {
                if (ext < 0.03f) continue;
                Vec3 rest = shoulder.add(look.scale(0.45)).add(0, -0.25, 0);
                Vec3 target = aim != null ? aim.world : eye.add(look.scale(Math.min(reach, 3.0)));
                end = rest.add(target.subtract(rest).scale(ext));
            }
            drawArm(ps, buf, cam, shoulder, end);
        }
        buf.endBatch(RenderType.debugFilledBox());
    }

    private static void drawArm(PoseStack ps, MultiBufferSource buf, Vec3 cam, Vec3 from, Vec3 to) {
        Vec3 d = to.subtract(from);
        double len = d.length();
        if (len < 0.05) return;
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float pitch = (float) Math.toDegrees(-Math.asin(Mth.clamp(d.y / len, -1.0, 1.0)));

        ps.pushPose();
        ps.translate(from.x - cam.x, from.y - cam.y, from.z - cam.z);
        ps.mulPose(Axis.YP.rotationDegrees(-yaw));
        ps.mulPose(Axis.XP.rotationDegrees(pitch));
        double w = 0.11;
        double sleeve = Math.min(len * 0.55, 0.55);
        DebugRenderer.renderFilledBox(ps, buf, new AABB(-w, -w, 0, w, w, sleeve), 0.25f, 0.35f, 0.60f, 1f);
        DebugRenderer.renderFilledBox(ps, buf, new AABB(-w * 0.9, -w * 0.9, sleeve, w * 0.9, w * 0.9, len),
                0.87f, 0.68f, 0.55f, 1f);
        DebugRenderer.renderFilledBox(ps, buf, new AABB(-w * 1.25, -w * 1.25, len - 0.12, w * 1.25, w * 1.25, len + 0.04),
                0.80f, 0.60f, 0.48f, 1f);
        ps.popPose();
    }
}
