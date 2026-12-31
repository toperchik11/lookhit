package lookhit;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.HashSet;
import java.util.Set;

public class LookHitClient implements ClientModInitializer {
    public static final MinecraftClient mc = MinecraftClient.getInstance();
    public static boolean esp = true;
    public static boolean autoHit = true;
    public static boolean autoTotem = true;
    public static boolean crystalAura = true;
    public static double hitRange = 4.5;
    public static final Set<String> friends = new HashSet<>();
    private static BlockPos pendingCrystal = null;

    @id86240433 (@Override)
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(c -> tick());
        WorldRenderEvents.AFTER_TRANSLUCENT.register(ESP::render);
    }

    static void tick() {
        if (mc.player == null || mc.world == null) return;
        if (autoTotem) AutoTotem.run();
        if (crystalAura) CrystalAura.run();
        if (autoHit) lookHit();
    }

    static class AutoTotem {
        static void run() {
            ClientPlayerEntity p = mc.player;
            if (p.getOffHandStack().getItem() == Items.TOTEM_OF_UNDYING) return;
            for (int i = 0; i < 9; i++) {
                if (p.getInventory().getStack(i).getItem() == Items.TOTEM_OF_UNDYING) {
                    mc.interactionManager.clickSlot(0, 45, 0, SlotActionType.SWAP, p);
                    mc.interactionManager.clickSlot(0, 36 + i, 0, SlotActionType.SWAP, p);
                    return;
                }
            }
        }
    }

    static class CrystalAura {
        static void run() {
            ClientPlayerEntity p = mc.player;

            if (pendingCrystal != null) {
                EndCrystalEntity c = mc.world.getEntitiesByClass(EndCrystalEntity.class,
                    new Box(pendingCrystal).expand(1.5), e -> true)
                    .stream().findFirst().orElse(null);
                if (c != null) {
                    mc.getNetworkHandler().sendPacket(
                        PlayerInteractEntityC2SPacket.attack(c, p.isSneaking()));
                    p.swingHand(Hand.MAIN_HAND);
                }
                pendingCrystal = null;
                return;
            }

            PlayerEntity target = findTarget(8.0);
            if (target == null) return;

            BlockPos feet = target.getBlockPos();
            BlockPos base = feet.down();

            var state = mc.world.getBlockState(base);
            boolean isObsidian = state.isOf(net.minecraft.block.Blocks.OBSIDIAN)
                              || state.isOf(net.minecraft.block.Blocks.BEDROCK);
            if (!isObsidian) {
                if (!state.isSolidBlock(mc.world, base)) return;
                placeBlock(base, Items.OBSIDIAN);
            }

            if (!mc.world.getBlockState(feet).isAir()) return;
            int crystalSlot = findSlot(Items.END_CRYSTAL);
            if (crystalSlot == -1) return;

            int prev = p.getInventory().selectedSlot;
            p.getInventory().selectedSlot =crystalSlot;

            Vec3d hit = new Vec3d(base.getX() + 0.5, base.getY() + 1.0, base.getZ() + 0.5);
            mc.getNetworkHandler().sendPacket(new PlayerInteractBlockC2SPacket(
                Hand.MAIN_HAND, new BlockHitResult(hit, Direction.UP, base, false), 0));
            p.swingHand(Hand.MAIN_HAND);

            pendingCrystal = feet;
            p.getInventory().selectedSlot = prev;
        }

        static void placeBlock(BlockPos pos, net.minecraft.item.Item item) {
            int slot = findSlot(item);
            if (slot == -1) return;
            ClientPlayerEntity p = mc.player;
            int prev = p.getInventory().selectedSlot;
            p.getInventory().selectedSlot = slot;

            BlockPos support = pos.down();
            Vec3d hit = new Vec3d(support.getX() + 0.5, support.getY() + 1.0, support.getZ() + 0.5);
            mc.getNetworkHandler().sendPacket(new PlayerInteractBlockC2SPacket(
                Hand.MAIN_HAND, new BlockHitResult(hit, Direction.UP, support, false), 0));
            p.swingHand(Hand.MAIN_HAND);

            p.getInventory().selectedSlot = prev;
        }

        static int findSlot(net.minecraft.item.Item item) {
            for (int i = 0; i < 9; i++)
                if (mc.player.getInventory().getStack(i).getItem() == item) return i;
            return -1;
        }
    }

    static void lookHit() {
        ClientPlayerEntity p = mc.player;
        Vec3d eye = p.getEyePos();
        Vec3d look = p.getRotationVec(1.0f);
        Vec3d end = eye.add(look.multiply(hitRange));

        PlayerEntity target = null;
        double bestDist = Double.MAX_VALUE;

        for (PlayerEntity other : mc.world.getPlayers()) {
            if (other == p || !other.isAlive()) continue;
            if (friends.contains(other.getName().getString())) continue;
            if (other.distanceTo(p) > hitRange) continue;

            Box box = other.getBoundingBox().expand(0.1);
            if (rayIntersectsBox(eye, end, box)) {
                double d = other.distanceTo(p);
                if (d < bestDist) {
                    bestDist = d;
                    target = other;
                }
            }
        }

        if (target != null) {
            p.swingHand(Hand.MAIN_HAND);
            mc.getNetworkHandler().sendPacket(
                PlayerInteractEntityC2SPacket.attack(target, p.isSneaking()));
        }
    }

    static boolean rayIntersectsBox(Vec3d start, Vec3d end, Box box) {
        Vec3d dir = end.subtract(start);
        double tmin = 0.0, tmax = 1.0;

        double[] o = {start.x, start.y, start.z};
        double[] d = {dir.x, dir.y, dir.z};
        double[] min = {box.minX, box.minY, box.minZ};
        double[] max = {box.maxX, box.maxY, box.maxZ};

        for (int i = 0; i < 3; i++) {
            if (Math.abs(d[i]) < 1e-8) {
                if (o[i] < min[i] || o[i] > max[i]) return false;
            } else {
                double t1 = (min[i] - o[i]) / d[i];
                double t2 = (max[i] - o[i]) / d[i];
                if (t1 > t2) { double tmp = t1; t1 = t2; t2 = tmp; }
                tmin = Math.max(tmin, t1);
                tmax = Math.min(tmax, t2);
                if (tmin > tmax) return false;
            }
        }
        return true;
    }

    static class ESP {
        static void render(net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext ctx) {
            if (!esp || mc.player == null || mc.world == null) return;
            MatrixStack m = ctx.matrixStack();
            Vec3d cam = ctx.camera().getPos();
            var vcp = mc.getBufferBuilders().getEntityVertexConsumers();
            var vc = vcp.getBuffer(RenderLayer.getLines());
            var pose = m.peek().getPositionMatrix();

            for (Entity e : mc.world.getEntities()) {
                if (!(e instanceof PlayerEntity) || e == mc.player) continue;
                Box b = e.getBoundingBox().offset(-cam.x, -cam.y, -cam.z);
                float x0=(float)b.minX, y0=(float)b.minY, z0=(float)b.minZ;
                float x1=(float)b.maxX, y1=(float)b.maxY, z1=(float)b.maxZ;
                float[][] ed = {
                    {x0,y0,z0,x1,y0,z0},{x1,y0,z0,x1,y0,z1},{x1,y0,z1,x0,y0,z1},{x0,y0,z1,x0,y0,z0},
                    {x0,y1,z0,x1,y1,z0},{x1,y1,z0,x1,y1,z1},{x1,y1,z1,x0,y1,z1},{x0,y1,z1,x0,y1,z0},
                    {x0,y0,z0,x0,y1,z0},{x1,y0,z0,x1,y1,z0},{x1,y0,z1,x1,y1,z1},{x0,y0,z1,x0,y1,z1}
                };
                for (float[] a : ed) {
                    vc.vertex(pose, a[0],a[1],a[2]).color(1f,1f,1f,1f).normal(0,1,0);
                    vc.vertex(pose, a[3],a[4],a[5]).color(1f,1f,1f,1f).normal(0,1,0);
                }
            }
            vcp.draw();
        }
    }
}
