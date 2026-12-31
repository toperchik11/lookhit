// LookHitClient.java — Fabric 1.21.4
// 瞄准自动攻击 + 好友过滤 + ESP + AutoTotem + CrystalAura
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

    // ---------- AUTO TOTEM ----------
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

    // ---------- CRYSTAL AURA ----------
    static class CrystalAura {
        static void run() {
            ClientPlayerEntity p = mc.player;

            // 1. если на прошлом тике поставили кристалл — бьём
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

            // 2. ищем ближайшего врага
            PlayerEntity target = findTarget(8.0);
            if (target == null) return;

            // 3. позиция под целью
            BlockPos feet = target.getBlockPos();
            BlockPos base = feet.down();

            // 4. если под ногами не обсидиан/бедрок — ставим обсидиан
            var state = mc.world.getBlockState(base);
            boolean isObsidian = state.isOf(net.minecraft.block.Blocks.OBSIDIAN)
                              || state.isOf(net.minecraft.block.Blocks.BEDROCK);
            if (!isObsidian) {