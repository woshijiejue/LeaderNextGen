package cn.leader.module.impl.combat;

import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.MoveInputEvent;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.manager.movement.MovementCorrection;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.impl.movement.Scaffold;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.network.ActionWindow;
import cn.leader.util.network.PacketUtil;
import cn.leader.util.player.AimUtil;
import cn.leader.util.player.EntityUtil;
import cn.leader.util.player.RotationUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

public class KillAura extends Module {

    private static final float BLOCK_SLOW = 0.2F;

    private final NumberValue range = new NumberValue("Range", 3.0F, 1.0F, 6.0F, 0.1F);
    private final BoolValue throughWalls = new BoolValue("Through Walls", false);
    private final NumberValue wallsRange = new NumberValue("Walls Range", 3.0F, 1.0F, 6.0F, 0.1F,
            this.throughWalls::getValue);
    private final ModeValue sort = new ModeValue("Sort", "Distance", "Distance", "Health", "Hurt Time");
    private final BoolValue playersOnly = new BoolValue("Players Only", true);

    private final ModeValue rotation = new ModeValue("Rotation", "Snap", "Snap", "Smooth");
    private final NumberValue rotationSpeed = new NumberValue("Rotation Speed", 180, 20, 180, 10,
            () -> this.rotation.is("Smooth"));
    private final ModeValue moveFix = new ModeValue("Move Fix", "Silent", "Silent", "Strict", "None");

    private final NumberValue cpsMin = new NumberValue("CPS Min", 10, 1, 20, 1);
    private final NumberValue cpsMax = new NumberValue("CPS Max", 14, 1, 20, 1);
    private final ModeValue keepSprintMode = new ModeValue("Keep Sprint Mode", "Grim", "Off", "Legit", "Grim");
    private final BoolValue swing = new BoolValue("Swing", true);

    private final ModeValue autoBlock = new ModeValue("Auto Block", "Off", "Off", "Hypixel", "Post");
    private final NumberValue blockRange = new NumberValue("Block Range", 4.0F, 0.0F, 6.0F, 0.1F,
            () -> !this.autoBlock.is("Off"));
    /**
     * 每 N 拍吃掉一个窗口发一次裸 use 刷新格挡（0 = 只在不攻击的空窗里机会式刷新）。
     * 每刷新一次就少一次攻击，20 APS 只出现在 0。
     */
    private final NumberValue blockRefresh = new NumberValue("Block Refresh", 0, 0, 20, 1,
            () -> this.autoBlock.is("Hypixel"));
    /** 挨打的下一拍做一次 release + use 硬刷新：服务端很可能刚把 itemInUse 清掉 */
    private final BoolValue hurtRefresh = new BoolValue("Hurt Refresh", true,
            () -> this.autoBlock.is("Hypixel"));
    /**
     * 1.8 服务端（客户端 ≥1.21.4 走 ViaVersion）会把剑判成可格挡物品，Grim 按 0.2 预测位移。
     * 本地必须同步减速，否则每拍 0.8×速度的 offset，Simulation 与 NoSlow 一起爆。
     * 纯现代服务端（剑不可用）必须关掉。
     */
    private final BoolValue blockSlow = new BoolValue("Block Slow", true,
            () -> !this.autoBlock.is("Off"));
    /** 跳过本地攻击冷却：剑 attackSpeed 1.6 会把速度锁在 1.6 APS，20 APS 必须绕开 */
    private final BoolValue ignoreCooldown = new BoolValue("Ignore Cooldown", true);
    /**
     * 严格模式：release / use / attack 各占一个 tick 窗口（Grim 的 PacketOrderI / J 要求）。
     * 关掉之后 release 和 attack（或 use）会挤在同一拍连发，跟 Leader Lite 的 Without No Slow 一致，
     * 手感最好，但只有不跑 Grim 的服务器能这么干。
     */
    private final BoolValue strictOrder = new BoolValue("Strict Order", true,
            () -> !this.autoBlock.is("Off"));

    private static final long ATTACK_EPSILON = 15L;
    private static final int IDLE_REFRESH_GAP = 8;

    private LivingEntity target;
    private float[] aimRotation;
    private long nextAttackAt;

    private boolean sprintPaused;
    private boolean sprintArmed;
    private int sprintTries;
    private boolean firstHit;
    private LivingEntity lastTarget;

    /** 服务端是否还认为我们在"使用物品"（1.8 手里举着剑格挡），只由我们自己发出去的 use / release 维护 */
    private boolean serverUsing;
    /** 硬刷新流程：已 release，下一拍补 use */
    private boolean pendingReuse;
    /** 本拍要执行一次硬刷新（挨打触发） */
    private boolean hardRefresh;
    /** 距离下一次计划内软刷新还有几拍 */
    private int refreshTicks;
    /** 空窗机会式刷新的间隔计数 */
    private int idleRefreshTicks;
    /** Post 模式：这一拍已经把盾放下去了，下一个窗口用来攻击 */
    private boolean postArmed;
    /** 同拍模式（Strict Order 关闭）下，一次组合动作共用同一个窗口 */
    private boolean bypassWindow;

    private int lastHurtTime;
    private int apsCount;
    private int aps;
    private long apsWindowStart;

    public KillAura() {
        super("KillAura", Category.Combat);
        setDescription("Automatically attacks the closest valid target");
    }

    @Override
    public void onEnable() {
        this.target = null;
        this.aimRotation = null;
        this.nextAttackAt = 0L;
        this.sprintPaused = false;
        this.sprintArmed = false;
        this.sprintTries = 0;
        this.firstHit = true;
        this.lastTarget = null;
        this.serverUsing = false;
        this.pendingReuse = false;
        this.hardRefresh = false;
        this.refreshTicks = 0;
        this.idleRefreshTicks = IDLE_REFRESH_GAP;
        this.postArmed = false;
        this.lastHurtTime = 0;
        this.apsCount = 0;
        this.aps = 0;
        this.apsWindowStart = System.currentTimeMillis();
    }

    @Override
    public void onDisable() {
        forceRelease();
        this.target = null;
        this.aimRotation = null;
        this.sprintPaused = false;
        this.sprintArmed = false;
        this.sprintTries = 0;
        this.postArmed = false;
        this.pendingReuse = false;
        this.hardRefresh = false;
        release();
    }

    @EventTarget
    public void onUpdate(UpdateEvent event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) {
            reset();
            return;
        }

        if (mc.player.isDeadOrDying() || mc.gui.screen() != null) {
            reset();
            return;
        }

        this.sprintArmed = this.sprintPaused;
        this.sprintPaused = false;

        tickAps();
        updateSuffix();
        detectHurt();

        this.target = selectTarget();

        if (this.target != this.lastTarget) {
            this.lastTarget = this.target;
            this.firstHit = true;
        }

        if (this.target == null) {
            this.aimRotation = null;
            this.postArmed = false;
            release();
            stopBlocking();
            return;
        }

        this.aimRotation = RotationUtil.getRotations(AimUtil.aimPoint(this.target));
        instance.getRotationManager().request(this, this.aimRotation, requestSpeed(), correction());

        if (this.autoBlock.is("Off")) {
            this.postArmed = false;
            stopBlocking();
            tryAttack();
            return;
        }

        tickAutoBlock();
    }

    /**
     * 所有动作都在 tick 头部（原版 handleKeybinds 的位置，移动包之前）发出，
     * 并且保证同一个 tick 窗口里只发一个"冲突动作"：
     * 攻击 / use / release 三者互斥，永远不会落进同一个 Grim 窗口。
     * <p>
     * 之前把 use / release 挪到移动包之后（post motion）是错的：
     * 那会让攻击（下一个 tick 头部，仍属于同一窗口）和 use 撞在一起触发 PacketOrderI，
     * 而且 release 发生在移动包之前、客户端减速却发生在下一次 aiStep，预测位移和实际位移差一拍，
     * Simulation 就是这么爆出来的。
     */
    private void tickAutoBlock() {
        if (!wantsBlock()) {
            this.postArmed = false;
            this.pendingReuse = false;
            this.hardRefresh = false;
            stopBlocking();
            return;
        }

        if (this.autoBlock.is("Post")) {
            tickPostBlock();
        } else {
            tickHypixelBlock();
        }
    }

    /**
     * Hypixel：格挡常驻（服务端一直处于 using），每拍打一次，攻击与补盾永不共享窗口。
     * <p>
     * 窗口预算（每 tick 一个窗口）：
     * <ul>
     *     <li>硬刷新（挨打触发）release + use = 2 拍</li>
     *     <li>计划内软刷新（Block Refresh）每 N 拍吃掉 1 拍</li>
     *     <li>机会式刷新：这一拍攻击没发出去（越界/冷却/窗口被占）就拿去补一个裸 use</li>
     *     <li>其余每一拍都是 ATTACK</li>
     * </ul>
     * 裸 use 在 1.8 服务端是幂等的：itemInUse 还在时 setItemInUse 是空操作，被清了就重新举起来，
     * 所以「不 release 也能刷新」，这是 20 APS 还能维持格挡的关键。
     */
    private void tickHypixelBlock() {
        if (this.pendingReuse) {
            if (startBlocking()) {
                this.pendingReuse = false;
                this.refreshTicks = refreshInterval();
            }
            return;
        }

        if (this.hardRefresh) {
            if (!this.serverUsing) {
                this.hardRefresh = false;
                return;
            }

            if (stopBlocking()) {
                this.hardRefresh = false;
                this.pendingReuse = true;
            }
            return;
        }

        if (!this.serverUsing) {
            if (startBlocking()) {
                this.refreshTicks = refreshInterval();
            }
            return;
        }

        int interval = refreshInterval();
        if (interval > 0 && --this.refreshTicks <= 0) {
            startBlocking();
            this.refreshTicks = interval;
            return;
        }

        if (tryAttack()) {
            this.idleRefreshTicks = IDLE_REFRESH_GAP;
            return;
        }

        if (--this.idleRefreshTicks <= 0) {
            startBlocking();
            this.idleRefreshTicks = IDLE_REFRESH_GAP;
        }
    }

    /**
     * Post：一次攻击拆成 release -> attack -> use 三步，每步独占一个窗口。
     * 攻击落在"已经放盾"的窗口上（服务端里攻击时不在格挡状态，伤害不打折），打完下一个窗口立刻重新举盾。
     */
    private void tickPostBlock() {
        if (this.postArmed) {
            this.postArmed = false;

            if (!tryAttack() && attackReady()) {
                this.postArmed = true; // 这一拍窗口被别人占了，顺延一拍继续打，别退回举盾
            }
            return;
        }

        if (!this.serverUsing) {
            startBlocking();
            return;
        }

        if (!attackReady()) return;

        if (stopBlocking()) {
            if (relaxed()) {
                // 同拍：放盾立刻打，再下一拍补 use（Leader Lite 的 Without No Slow 就是这个形状）
                this.bypassWindow = true;
                tryAttack();
                this.bypassWindow = false;
                this.postArmed = false;
            } else {
                this.postArmed = true;
            }
        }
    }

    private boolean relaxed() {
        return !this.strictOrder.getValue();
    }

    private boolean reserve() {
        return this.bypassWindow || ActionWindow.tryUse();
    }

    private int refreshInterval() {
        return this.blockRefresh.getValue().intValue();
    }

    private void tickAps() {
        long now = System.currentTimeMillis();
        if (now - this.apsWindowStart >= 1000L) {
            this.aps = this.apsCount;
            this.apsCount = 0;
            this.apsWindowStart = now;
        }
    }

    /** hurtTime 在受伤那一拍被置成 10，靠它抓"刚被打"的瞬间 */
    private void detectHurt() {
        if (mc.player == null) return;

        int hurtTime = mc.player.hurtTime;
        if (this.hurtRefresh.getValue() && hurtTime == 10 && this.lastHurtTime != 10
                && !this.pendingReuse && this.autoBlock.is("Hypixel")) {
            this.hardRefresh = true;
        }
        this.lastHurtTime = hurtTime;
    }

    /** HUD 后缀：模式 · 是否举盾 · 实测 APS，三项都能直接反查 autoblock 是否真的在跑 */
    private void updateSuffix() {
        StringBuilder suffix = new StringBuilder();

        if (!this.autoBlock.is("Off")) {
            suffix.append(this.autoBlock.getValue());
            if (this.serverUsing) {
                suffix.append(" · Block");
            }
        }

        if (this.aps > 0) {
            if (suffix.length() > 0) suffix.append(" · ");
            suffix.append(this.aps).append(" APS");
        }

        setSuffix(suffix.toString());
    }

    private boolean startBlocking() {
        if (mc.player == null || mc.gameMode == null) return false;
        if (!reserve()) return false;

        EntityUtil.interactItem(mc.player, InteractionHand.MAIN_HAND);
        this.serverUsing = true;
        return true;
    }

    /**
     * 放盾，返回 true 表示这一拍真的把 RELEASE_USE_ITEM 发出去了。
     * 窗口被别人占用时返回 false，下一个 tick 再试，绝不硬塞进同一个窗口。
     */
    private boolean stopBlocking() {
        if (!this.serverUsing) return false;

        if (mc.getConnection() == null) {
            this.serverUsing = false;
            return true;
        }

        if (!reserve()) return false;

        this.serverUsing = false;
        PacketUtil.sendPacket(new ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN));
        return true;
    }

    /** 关闭模块 / 死亡时用，不再考虑窗口占用，状态一定要收干净 */
    private void forceRelease() {
        if (!this.serverUsing) return;

        this.serverUsing = false;

        if (mc.getConnection() == null) return;

        PacketUtil.sendPacket(new ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN));
    }

    private boolean wantsBlock() {
        return !this.autoBlock.is("Off")
                && this.target != null
                && this.target.isAlive()
                && mc.player.getMainHandItem().is(ItemTags.SWORDS)
                && !scaffoldBusy()
                && mc.player.distanceTo(this.target) <= this.blockRange.getValue().doubleValue();
    }

    private boolean scaffoldBusy() {
        Scaffold scaffold = getModule(Scaffold.class);
        return scaffold != null && scaffold.isEnabled();
    }

    private boolean attackReady() {
        if (mc.player == null || this.target == null) return false;
        // 允许 15ms 的提前量：CPS 拉到 20 时正好每拍一下，不会因为 tick 抖动掉成 10 APS
        if (System.currentTimeMillis() + ATTACK_EPSILON < this.nextAttackAt) return false;
        if (mc.player.isUsingItem()) return false;
        if (!this.ignoreCooldown.getValue() && mc.player.getAttackStrengthScale(0.5F) < 1.0F) return false;

        return inRange(this.target);
    }

    private boolean tryAttack() {
        if (!attackReady()) return false;

        if (!this.firstHit && this.keepSprintMode.is("Legit") && this.target.hurtTime > 2) return false;

        // 20 APS 下暂停疾跑会把攻击推迟一拍，等于腰斩 APS，直接跳过
        if (!isMaxSpeed() && !this.firstHit && pauseSprint()) return false;

        if (!reserve()) return false;

        if (mc.gameMode != null) {
            mc.gameMode.attack(mc.player, this.target);
        }

        if (this.swing.getValue()) {
            mc.player.swing(InteractionHand.MAIN_HAND);
        }

        this.sprintArmed = false;
        this.sprintTries = 0;
        this.firstHit = false;
        this.nextAttackAt = System.currentTimeMillis() + clickInterval();
        this.apsCount++;
        return true;
    }

    private boolean isMaxSpeed() {
        return this.ignoreCooldown.getValue() && maxCps() >= 19.0F;
    }

    private float maxCps() {
        return Math.max(1.0F, Math.max(this.cpsMin.getValue(), this.cpsMax.getValue()));
    }

    private boolean pauseSprint() {
        if (!this.keepSprintMode.is("Grim") || mc.player == null) return false;
        if (!mc.player.isSprinting()) return false;

        if (this.sprintArmed && ++this.sprintTries > 3) {
            this.sprintTries = 0;
            return false;
        }

        this.sprintPaused = true;
        this.sprintArmed = false;
        mc.player.setSprinting(false);
        return true;
    }

    @EventTarget
    public void onMoveInput(MoveInputEvent event) {
        if (this.sprintPaused && this.keepSprintMode.is("Grim")) {
            event.setSprint(false);
        }

        // serverUsing 在 tick 头部（移动包之前）就已经翻转，这里同步减速，
        // 和 Grim 按包序算出来的 tick 完全对齐
        if (this.blockSlow.getValue() && this.serverUsing) {
            event.setForward(event.getForward() * BLOCK_SLOW);
            event.setStrafe(event.getStrafe() * BLOCK_SLOW);
        }
    }

    private long clickInterval() {
        float min = Math.min(this.cpsMin.getValue(), this.cpsMax.getValue());
        float max = Math.max(this.cpsMin.getValue(), this.cpsMax.getValue());
        float cps = min + ThreadLocalRandom.current().nextFloat() * (max - min);

        return (long) (1000.0F / Math.max(1.0F, cps));
    }

    private LivingEntity selectTarget() {
        double reach = effectiveRange();
        AABB area = mc.player.getBoundingBox().inflate(reach + 1.0D);

        List<LivingEntity> candidates = new ArrayList<>(mc.level.getEntitiesOfClass(LivingEntity.class, area,
                entity -> entity != mc.player
                        && EntityUtil.isSelected(entity)
                        && (!this.playersOnly.getValue() || entity instanceof Player)
                        && mc.player.distanceTo(entity) <= reach));

        candidates.removeIf(entity -> !visible(entity));
        if (candidates.isEmpty()) return null;

        candidates.sort(comparator());
        return candidates.get(0);
    }

    private Comparator<LivingEntity> comparator() {
        return switch (this.sort.getValue()) {
            case "Health" -> Comparator.comparingDouble(LivingEntity::getHealth);
            case "Hurt Time" -> Comparator.comparingInt((LivingEntity entity) -> -entity.hurtTime);
            default -> Comparator.comparingDouble(entity -> mc.player.distanceToSqr(entity));
        };
    }

    private boolean inRange(LivingEntity entity) {
        return mc.player.distanceTo(entity) <= effectiveRange() && visible(entity);
    }

    private double effectiveRange() {
        return this.throughWalls.getValue()
                ? this.wallsRange.getValue().doubleValue()
                : this.range.getValue().doubleValue();
    }

    private boolean visible(LivingEntity entity) {
        if (this.throughWalls.getValue()) return true;

        Vec3 eye = mc.player != null ? mc.player.getEyePosition() : null;
        Vec3 point = AimUtil.aimPoint(entity);

        BlockHitResult hit = mc.level.clip(new ClipContext(eye, point,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));

        return hit.getType() == HitResult.Type.MISS;
    }

    private float requestSpeed() {
        return this.rotation.is("Smooth") ? this.rotationSpeed.getValue() : 180.0F;
    }

    private MovementCorrection correction() {
        return switch (this.moveFix.getValue()) {
            case "Strict" -> MovementCorrection.Strict;
            case "None" -> MovementCorrection.None;
            default -> MovementCorrection.Silent;
        };
    }

    private void reset() {
        forceRelease();
        this.target = null;
        this.aimRotation = null;
        this.postArmed = false;
        this.pendingReuse = false;
        this.hardRefresh = false;
        release();
    }

    private void release() {
        if (instance != null && instance.getRotationManager() != null) {
            instance.getRotationManager().clearRequest(this);
        }
    }

    public LivingEntity getTarget() {
        return this.target;
    }

    public float[] getAimRotation() {
        return this.aimRotation;
    }

    public long getNextAttackAt() {
        return this.nextAttackAt;
    }

    public boolean isRenderBlock() {
        return false;
    }

    public boolean isUseKeyPressedByUs() {
        return false;
    }
}
