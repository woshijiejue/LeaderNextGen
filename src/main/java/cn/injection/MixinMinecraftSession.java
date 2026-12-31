package cn.injection;

import cn.injection.accessor.RealmsAvailabilityAccessor;
import cn.injection.accessor.RealmsClientAccessor;
import cn.leader.account.MinecraftAccountSession;
import cn.leader.account.MinecraftSessionSwitcher;
import cn.leader.account.PendingMinecraftSession;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.authlib.minecraft.UserApiService;
import com.mojang.authlib.yggdrasil.ProfileResult;
import com.mojang.authlib.yggdrasil.YggdrasilAuthenticationService;
import com.mojang.realmsclient.gui.RealmsDataFetcher;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.screens.social.PlayerSocialManager;
import net.minecraft.client.gui.screens.social.RemoteFriendListUpdateHandler;
import net.minecraft.client.main.GameConfig;
import net.minecraft.client.multiplayer.ProfileKeyPairManager;
import net.minecraft.client.multiplayer.chat.report.ReportEnvironment;
import net.minecraft.client.multiplayer.chat.report.ReportingContext;
import net.minecraft.client.telemetry.ClientTelemetryManager;
import net.minecraft.network.Connection;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.concurrent.CompletableFuture;

@Mixin(Minecraft.class)
public abstract class MixinMinecraftSession implements MinecraftSessionSwitcher {
    @Shadow @Final @Mutable private User user;
    @Shadow @Final @Mutable private CompletableFuture<ProfileResult> profileFuture;
    @Shadow @Final @Mutable private UserApiService userApiService;
    @Shadow @Final @Mutable private CompletableFuture<UserApiService.UserProperties> userPropertiesFuture;
    @Shadow @Final @Mutable private PlayerSocialManager playerSocialManager;
    @Shadow @Final @Mutable private RemoteFriendListUpdateHandler remoteFriendListUpdateHandler;
    @Shadow @Final @Mutable private ProfileKeyPairManager profileKeyPairManager;
    @Shadow @Final @Mutable private ClientTelemetryManager telemetryManager;
    @Shadow @Final @Mutable private RealmsDataFetcher realmsDataFetcher;
    @Shadow private ReportingContext reportingContext;
    @Shadow private Connection pendingConnection;

    @Unique private YggdrasilAuthenticationService leader$authentication;

    @ModifyVariable(method = "<init>", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/Minecraft;instance:Lnet/minecraft/client/Minecraft;",
            shift = At.Shift.AFTER, opcode = Opcodes.PUTSTATIC), argsOnly = true)
    private GameConfig leader$consumeLegacySession(GameConfig config) {
        return PendingMinecraftSession.apply(config);
    }

    @Redirect(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/User;getSessionId()Ljava/lang/String;"))
    private String leader$redactSessionId(User user) {
        return "[redacted]";
    }

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Minecraft;createUserApiService(Lcom/mojang/authlib/yggdrasil/YggdrasilAuthenticationService;Lnet/minecraft/client/main/GameConfig;)Lcom/mojang/authlib/minecraft/UserApiService;"))
    private UserApiService leader$captureAuthentication(YggdrasilAuthenticationService authentication,
                                                       GameConfig config, Operation<UserApiService> original) {
        leader$authentication = authentication;
        return original.call(authentication, config);
    }

    @Override
    public YggdrasilAuthenticationService leader$authenticationService() {
        return leader$authentication;
    }

    @Override
    public boolean leader$canSwitchAccount(boolean offline) {
        var minecraft = (Minecraft) (Object) this;
        return minecraft.isSameThread() && minecraft.isGameLoadFinished() && (offline || !minecraft.isOfflineDeveloperMode())
                && minecraft.level == null && minecraft.getConnection() == null
                && pendingConnection == null && !minecraft.hasSingleplayerServer();
    }

    @Override
    public boolean leader$switchAccount(MinecraftAccountSession session) {
        if (!leader$canSwitchAccount(session.offline())) return false;
        var minecraft = (Minecraft) (Object) this;
        var nextKeyPair = session.offline() ? ProfileKeyPairManager.EMPTY_KEY_MANAGER
                : ProfileKeyPairManager.create(session.api(), session.user(), minecraft.gameDirectory.toPath());
        var nextReporting = ReportingContext.create(ReportEnvironment.local(), session.api());
        var nextRealms = RealmsClientAccessor.createForSession(
                session.user().getSessionId(), session.user().getName(), minecraft);
        var nextRealmsData = new RealmsDataFetcher(nextRealms);
        var nextTelemetry = new ClientTelemetryManager(minecraft, session.api(), session.user());
        var nextFriends = new RemoteFriendListUpdateHandler(session.friends(), minecraft);

        // The social manager reads the current account's privileges during construction.
        var previousProperties = userPropertiesFuture;
        userPropertiesFuture = CompletableFuture.completedFuture(session.properties());
        PlayerSocialManager nextSocial;
        try {
            nextSocial = new PlayerSocialManager(minecraft, session.api(), session.friends(), nextFriends);
            if (session.offline()) nextSocial.setFriendListEnabled(false);
        } catch (RuntimeException | LinkageError failure) {
            userPropertiesFuture = previousProperties;
            nextFriends.close();
            nextTelemetry.close();
            throw failure;
        }

        var previousFriends = remoteFriendListUpdateHandler;
        var previousTelemetry = telemetryManager;
        user = session.user();
        profileFuture = CompletableFuture.completedFuture(session.profile());
        userApiService = session.api();
        profileKeyPairManager = nextKeyPair;
        reportingContext = nextReporting;
        playerSocialManager = nextSocial;
        remoteFriendListUpdateHandler = nextFriends;
        telemetryManager = nextTelemetry;
        realmsDataFetcher = nextRealmsData;
        RealmsClientAccessor.setRealmsClientInstance(nextRealms);
        RealmsAvailabilityAccessor.setFuture(null);

        previousFriends.close();
        previousTelemetry.close();
        if (nextSocial.isFriendListEnabled()) nextFriends.start();
        minecraft.updateTitle();
        return true;
    }
}
