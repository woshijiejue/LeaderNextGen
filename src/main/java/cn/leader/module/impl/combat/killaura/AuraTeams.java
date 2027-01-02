package cn.leader.module.impl.combat.killaura;

import cn.leader.event.base.annotation.EventPriority;
import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.PacketEvent;
import cn.leader.event.impl.WorldEvent;
import cn.leader.util.IMinecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** Scoreboard teams may be split per player on servers with custom nametags. */
public final class AuraTeams implements IMinecraft {
    private static final Pattern MARKER = Pattern.compile(
            "(?i)^\\s*(?:\\[([a-z]|\\d{1,3})]|([a-z])(?=\\s)|\\[(red|blue|green|yellow|aqua|white|pink|gray|grey)])");
    private record Egg(EntityType<?> type, Vec3 position, int tick) {}
    private final ArrayDeque<Egg> eggs = new ArrayDeque<>();
    private final LinkedHashSet<UUID> summons = new LinkedHashSet<>();

    public AuraTeams() {
        // The player can summon a mob before enabling KillAura.
        instance.getEventManager().register(this);
    }

    @EventTarget
    public void onWorld(WorldEvent event) {
        eggs.clear();
        summons.clear();
    }

    @EventTarget
    @EventPriority(Integer.MAX_VALUE)
    public void onPacket(PacketEvent event) {
        if (event.isCancelled() || mc.player == null) return;
        int tick = mc.player.tickCount;
        if (event.getType() == PacketEvent.Type.Send
                && (event.getPacket() instanceof ServerboundUseItemOnPacket
                || event.getPacket() instanceof ServerboundUseItemPacket)) {
            var hand = event.getPacket() instanceof ServerboundUseItemOnPacket use ? use.getHand()
                    : ((ServerboundUseItemPacket) event.getPacket()).getHand();
            var stack = mc.player.getItemInHand(hand);
            if (!(stack.getItem() instanceof SpawnEggItem)) return;
            Vec3 position;
            if (event.getPacket() instanceof ServerboundUseItemOnPacket use) {
                position = Vec3.atCenterOf(use.getHitResult().getBlockPos().relative(use.getHitResult().getDirection()));
            } else {
                position = mc.player.getEyePosition().add(
                        Vec3.directionFromRotation(mc.player.getXRot(), mc.player.getYRot()).scale(3D));
            }
            if (eggs.size() >= 8) eggs.removeFirst();
            eggs.addLast(new Egg(SpawnEggItem.getType(stack),
                    position, tick));
        } else if (!eggs.isEmpty() && event.getType() == PacketEvent.Type.Received
                && event.getPacket() instanceof ClientboundAddEntityPacket spawn) {
            eggs.removeIf(egg -> tick < egg.tick() || tick - egg.tick() > 12);
            for (var it = eggs.iterator(); it.hasNext();) {
                Egg egg = it.next();
                if (egg.type() == spawn.getType() && egg.position().distanceToSqr(spawn.getX(), spawn.getY(), spawn.getZ()) <= 2.25D) {
                    it.remove();
                    if (summons.size() >= 128) summons.removeFirst();
                    summons.add(spawn.getUUID());
                    break;
                }
            }
        }
    }

    public boolean friendly(LivingEntity entity) {
        Player self = mc.player;
        if (entity == self || self.isAlliedTo(entity)) return true;
        if (entity instanceof OwnableEntity owned && owned.getOwnerReference() != null) {
            if (owned.getOwnerReference().matches(self)) return true;
            if (owned.getOwner() instanceof Player player) return sameTeam(self, player);
        }
        if (entity instanceof Player player) return sameTeam(self, player);
        if (summons.contains(entity.getUUID()) || sameBadge(self, entity)) return true;
        Component label = entity.getCustomName();
        return label != null && namedSummon(self.getScoreboardName(), label.getString());
    }

    static boolean namedSummon(String name, String text) {
        String label = strip(text).toLowerCase(Locale.ROOT);
        String owner = name.toLowerCase(Locale.ROOT);
        return label.startsWith(owner + "'s ") || label.startsWith(owner + "’s ")
                || label.startsWith(owner + "的") || label.endsWith(" (" + owner + ")");
    }

    public static boolean sameTeam(Player self, Player other) {
        if (self == other || self.isAlliedTo(other)) return true;
        String a = marker(prefix(self)), b = marker(prefix(other));
        if (a != null && b != null) return a.equals(b);
        if (sameBadge(self, other)) return true;
        if (self.getTeam() != null && other.getTeam() != null
                && self.getTeam().getColor().isPresent() && other.getTeam().getColor().isPresent()) return false;
        var helmet = self.getItemBySlot(EquipmentSlot.HEAD).get(DataComponents.DYED_COLOR);
        return helmet != null && helmet.equals(other.getItemBySlot(EquipmentSlot.HEAD).get(DataComponents.DYED_COLOR));
    }

    private static boolean sameBadge(Player self, LivingEntity other) {
        var a = self.getTeam();
        var b = other.getTeam();
        if (a == null || b == null) return false;
        String left = marker(a.getPlayerPrefix().getString()), right = marker(b.getPlayerPrefix().getString());
        if (left != null && right != null) return left.equals(right);
        return a.getColor().isPresent() && a.getColor().equals(b.getColor())
                && a.getColor().get().rgb() != 0xFFFFFF;
    }

    private static String prefix(Player player) {
        var team = player.getTeam();
        String prefix = team == null ? "" : team.getPlayerPrefix().getString();
        if (marker(prefix) != null || mc.getConnection() == null) return prefix;
        var info = mc.getConnection().getPlayerInfo(player.getUUID());
        return info == null || info.getTabListDisplayName() == null ? prefix : info.getTabListDisplayName().getString();
    }

    private static String strip(String name) {
        return name.indexOf('§') < 0 ? name : name.replaceAll("§.", "");
    }

    static String marker(String text) {
        var match = MARKER.matcher(strip(text));
        if (!match.find()) return null;
        return match.group().trim().replace("[", "").replace("]", "").toUpperCase(Locale.ROOT);
    }
}
