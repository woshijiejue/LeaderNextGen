package cn.leader.module.impl.combat.autoprojectiles;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class ProjectileCheck {
    private static final Vec3 EYE = new Vec3(0, 1.52, 0);
    private static int checks;
    private static int intercepts;

    public static void main(String[] args) {
        checkHookPass();
        checkLatency();
        checkForecasts();
        checkLatencyMatrix();
        checkFlightRecurrence();
        checkRodTiming();
        checkHighLatencyTrack();
        var track = new ProjectileIntercept.Track();
        for (int tick = 0; tick < 14; tick++) {
            double x = ((tick / 2) * 2 - 12) * 0.25;
            track.sample(new Vec3(x, 0, 6), Vec3.ZERO, tick, tick == 0);
        }
        check(Math.abs(track.velocity().x - 0.25) < 0.001, "batched movement");
        check(track.age() == 1 && track.predictable(EYE, 5), "straight sprint");
        track.sample(new Vec3(-0.4, 0, 6), Vec3.ZERO, 14, false);
        check(!track.predictable(EYE, 5), "direction reversal");
        for (int tick = 15; tick < 28; tick++) {
            track.sample(new Vec3(-0.4, 0, 6), Vec3.ZERO, tick, false);
        }
        check(track.velocity().horizontalDistance() == 0 && track.predictable(EYE, 5), "stopped");
        track.sample(new Vec3(3, 0, 6), Vec3.ZERO, 28, true);
        check(!track.predictable(EYE, 5), "target switch");
        for (int tick = 0; tick < 80; tick++) {
            track.sample(new Vec3(0.06 * tick, 0, 7), Vec3.ZERO, tick, tick == 0);
        }
        check(track.predictable(EYE, 5), "slow movement after ring wrap");
        for (boolean rod : new boolean[]{false, true}) {
            var flight = ProjectileIntercept.Flight.legacy(rod);
            var aim = ProjectileIntercept.solve(flight, EYE, Vec3.ZERO,
                    t -> new Vec3(1 - 0.24 * t, 1.2, 7)).getFirst();
            Vec3 point = flight.position(aim.start(), aim.launch(), aim.ticks());
            check(point.distanceTo(new Vec3(1 - 0.24 * aim.ticks(), 1.2, 7)) < 0.003, "legacy intercept");
        }
        System.out.println("Projectile checks passed: " + checks + " assertions, " + intercepts + " latency/flight intercepts");
    }

    private static void checkLatency() {
        var latency = new ProjectilePrediction.Latency();
        latency.sample(400, 0);
        check(latency.roundTripTicks(1000) == 8D, "400ms is eight RTT ticks, not sixteen");
        latency.sample(800, 1);
        check(latency.roundTripTicks(1000) == 8D, "one ping observation per second");
        latency.sample(800, 20);
        check(latency.roundTripTicks(1000) == 14D && latency.jitterTicks() == 2D, "fast congestion and jitter estimate");
        check(latency.roundTripTicks(500) == 10D, "configured RTT cap");
        latency.sample(100, 40);
        check(latency.roundTripTicks(1000) == 11D, "slow recovery avoids aim oscillation");
        latency.reset();
        check(latency.roundTripTicks(1000) == 0D && latency.jitterTicks() == 0D, "session reset");
    }

    private static void checkForecasts() {
        AABB body = new AABB(-.3, 0, -.3, .3, 1.8, .3);
        ProjectilePrediction.Collision floor = (box, v) -> new Vec3(v.x, Math.max(v.y, -box.minY), v.z);
        var sprint = ProjectilePrediction.offsets(body, new Vec3(.28, 0, 0), true, .08, .98, 0, floor);
        check(Math.abs(sprint[40].x - 11.2) < 1e-8 && sprint[40].y == 0, "long forecast stays grounded");
        var wall = ProjectilePrediction.offsets(body, new Vec3(.28, 0, 0), true, .08, .98, 0,
                (box, v) -> new Vec3(Math.min(v.x, Math.max(0, 2 - box.maxX)), Math.max(v.y, -box.minY), v.z));
        check(Math.abs(wall[40].x - 1.7) < 1e-8, "body stops at wall rather than predicting through it");
        var jump = ProjectilePrediction.offsets(body, new Vec3(.2, .42, 0), false, .08, .98, 0, floor);
        check(jump[5].y > 1 && jump[15].y == 0 && jump[40].y == 0, "jump apex and actual landing");
        var ledge = ProjectilePrediction.offsets(body, new Vec3(.28, 0, 0), true, .08, .98, 0,
                (box, v) -> box.minX < .7 ? floor.move(box, v) : v);
        check(ledge[12].y < -1, "walk off ledge starts falling despite initial onGround");
        var ceiling = ProjectilePrediction.offsets(body, new Vec3(0, .42, 0), false, .08, .98, 0,
                (box, v) -> new Vec3(v.x, Math.max(-box.minY, Math.min(v.y, 2 - box.maxY)), v.z));
        check(ceiling[1].y <= .2 + 1e-8 && ceiling[8].y == 0, "head collision cancels ascent and lands");
        var knockback = ProjectilePrediction.offsets(body, new Vec3(.8, .35, 0), false, .08, .98, 0, floor);
        check(knockback[20].x > 6 && knockback[20].x < 12, "knockback decays without erasing initial impulse");
        check(ProjectilePrediction.at(sprint, 4.5).distanceTo(new Vec3(1.26, 0, 0)) < 1e-8, "subtick interpolation");
    }

    private static void checkLatencyMatrix() {
        var flights = new ProjectileIntercept.Flight[]{ProjectileIntercept.Flight.legacy(false), ProjectileIntercept.Flight.legacy(true),
                new ProjectileIntercept.Flight(1.5 * .99, .99, .03 * .99, 0), new ProjectileIntercept.Flight(.6, .92, .03, .3, .5)};
        for (var flight : flights) for (int ping : new int[]{0, 50, 100, 200, 400, 600, 1000}) {
            for (double range : new double[]{4, 6, 8}) for (double strafe : new double[]{-.28, 0, .1, .28}) {
                double lead = ping / 50D;
                Vec3 base = new Vec3(-strafe * lead, .9, range);
                var solutions = ProjectileIntercept.solve(flight, EYE, Vec3.ZERO,
                        t -> base.add(strafe * (t + lead), 0, 0));
                check(!solutions.isEmpty(), "reachable moving target at RTT=" + ping + ", range=" + range);
                var aim = solutions.getFirst();
                // Independent per-tick integrator, not Flight.position, validates the solved arc.
                Vec3 landed = integrate(flight, aim.start(), aim.launch(), aim.ticks());
                Vec3 actual = new Vec3(strafe * aim.ticks(), .9, range);
                check(landed.distanceTo(actual) < .006, "latency compensated interception error at RTT=" + ping);
                intercepts++;
            }
        }
    }

    private static Vec3 integrate(ProjectileIntercept.Flight flight, Vec3 start, Vec3 launch, double time) {
        Vec3 point = start;
        Vec3 v = launch;
        for (int tick = 0; tick < Math.ceil(time); tick++) {
            if (!flight.gravityAfterMove()) v = v.add(0, -flight.gravity(), 0);
            point = point.add(v.scale(Math.min(1D, time - tick)));
            v = v.scale(flight.drag());
            if (flight.gravityAfterMove()) v = v.add(0, -flight.gravity(), 0);
        }
        return point;
    }

    private static void checkFlightRecurrence() {
        for (boolean rod : new boolean[]{true, false}) for (boolean legacy : new boolean[]{true, false}) {
            var flight = legacy ? ProjectileIntercept.Flight.legacy(rod)
                    : rod ? new ProjectileIntercept.Flight(.6, .92, .03, .3, .5) : new ProjectileIntercept.Flight(1.485, .99, .0297, 0);
            Vec3 launch = new Vec3(.2, .3, 1.2);
            for (double time : new double[]{.5, 1, 2.3, 5, 17.8, 40}) {
                check(flight.position(EYE, launch, time).distanceTo(integrate(flight, EYE, launch, time)) < 1e-9,
                        "closed form matches independent discrete motion");
            }
        }
    }

    private static void checkRodTiming() {
        for (int ping : new int[]{0, 100, 200, 400, 600, 1000}) {
            double rtt = ping / 50D;
            int deadline = (int) Math.ceil(6.5 + rtt + 2);
            check(!ProjectilePrediction.reelReady(deadline - 1, 6.5, rtt, 0, 10, false, false, false), "no premature reel RTT=" + ping);
            check(ProjectilePrediction.reelReady(deadline, 6.5, rtt, 0, 2, false, false, false), "reel confirmed miss RTT=" + ping);
            check(!ProjectilePrediction.reelReady(deadline, 6.5, rtt, 0, 1, false, false, false), "one-frame pass not enough");
            check(ProjectilePrediction.reelReady(1, 6.5, rtt, 0, 0, true, false, false), "server hook confirmation reels promptly");
        }
        check(ProjectilePrediction.reelReady(60, 20, 20, 4, 0, false, false, true), "watchdog ends missing impact state");
    }

    private static void checkHighLatencyTrack() {
        for (int interval : new int[]{1, 2, 3}) {
            var track = new ProjectileIntercept.Track();
            for (int tick = 0; tick < 60; tick++) track.sample(new Vec3((tick / interval) * interval * .28, 0, 6), Vec3.ZERO, tick, tick == 0);
            check(Math.abs(track.velocity().x - .28) < .08, "batched sprint estimate interval=" + interval);
            // Reset after a teleport even if the player identity stays the same.
            track.sample(new Vec3(100, 0, 6), Vec3.ZERO, 60, false);
            check(!track.predictable(EYE, 25), "teleport invalidates long prediction");
        }
        var stable = new ProjectileIntercept.Track();
        for (int tick = 0; tick < 40; tick++) stable.sample(new Vec3(tick * .32, 0, 6), Vec3.ZERO, tick, tick == 0);
        check(stable.velocity().x > .30, "do not clamp speed-effect target to ordinary sprint");
        check(stable.predictable(EYE, 25) && stable.confident(25, 0, .3), "stable strafe remains usable at high latency");
        stable.sample(new Vec3(12, 0, 6), Vec3.ZERO, 40, false);
        check(!stable.confident(25, 0, .3), "long horizon rejects sudden stop or reversal");
    }

    private static void checkHookPass() {
        AABB body = new AABB(-.3, 0, 5.7, .3, 1.8, 6.3);
        Vec3 forward = new Vec3(0, 0, 1);
        check(!ProjectileIntercept.pastTarget(forward, new Vec3(5, 4, 5.9), body), "sideways miss is not behind");
        check(!ProjectileIntercept.pastTarget(forward, new Vec3(0, 1, 6.3), body), "still at back edge");
        check(ProjectileIntercept.pastTarget(forward, new Vec3(-1, 1, 6.31), body), "passed back edge");
        check(!ProjectileIntercept.pastTarget(forward, new Vec3(-1, 1, 6.31), body.move(0, 0, 1)), "moving target");
        for (int sx : new int[]{-1, 1}) {
            for (int sz : new int[]{-1, 1}) {
                Vec3 diagonal = new Vec3(sx, 0, sz).normalize();
                Vec3 center = body.getCenter();
                check(!ProjectileIntercept.pastTarget(diagonal, center.add(diagonal.scale(.4)), body), "inside corner");
                check(ProjectileIntercept.pastTarget(diagonal, center.add(diagonal.scale(.45)), body), "past corner");
            }
        }
    }

    private static void check(boolean success, String test) {
        checks++;
        if (!success) throw new AssertionError(test);
    }
}
