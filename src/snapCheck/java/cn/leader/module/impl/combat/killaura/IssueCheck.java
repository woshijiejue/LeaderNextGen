package cn.leader.module.impl.combat.killaura;

import cn.leader.util.player.VisibleFaces;

import cn.leader.module.impl.combat.KillAura;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Offline checks for the three issue fixes that do not require a client. */
public final class IssueCheck {
    public static void main(String[] args) {
        check(AuraTeams.namedSummon("Alice", "Alice's Wolf"), "owner named summon");
        check(AuraTeams.namedSummon("Alice", "Alice的狼"), "owner Chinese summon");
        check(!AuraTeams.namedSummon("Alice", "Bob's Wolf"), "other owner summon");
        check("RED".equals(AuraTeams.marker("[red] Alice")), "team marker");
        check(AuraTeams.marker("§c[RED] Alice") != null, "formatted marker");

        AABB box = new AABB(-.3, 0, 4.7, .3, 1.8, 5.3);
        Vec3 eye = new Vec3(0, 1.52, 0);
        Vec3 exposed = KillAura.exposedPoint(eye, box, 6D, p -> p.x >= -.01D);
        check(exposed != null && exposed.x >= -.01D, "find exposed collision-box point");
        check(KillAura.exposedPoint(eye, box, 1D, p -> false) == null, "respect reach and ray");

        VisibleFaces visible = new VisibleFaces(box.move(-eye.x, -eye.y, -eye.z));
        visible.subtract(new AABB(-1, -2, 2, 0, 2, 3));
        check(!visible.faces().isEmpty(), "partially exposed collision box");
        Vec3 ray = VisibleFaces.center(visible.faces().getFirst()).normalize();
        check(ray.x > 0 && box.clip(eye, eye.add(ray.scale(6))).isPresent(), "aim at the uncovered face");
        check(box.clip(eye, eye.add(ray)).isEmpty(), "respect reach");
        visible.subtract(new AABB(-1, -2, 2, 1, 2, 3));
        check(visible.faces().isEmpty(), "fully occluded collision box");
        System.out.println("Issue checks passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
