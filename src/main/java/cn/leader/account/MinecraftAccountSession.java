package cn.leader.account;

import com.mojang.authlib.exceptions.AuthenticationException;
import com.mojang.authlib.exceptions.InvalidCredentialsException;
import com.mojang.authlib.minecraft.MinecraftSessionService;
import com.mojang.authlib.minecraft.UserApiService;
import com.mojang.authlib.yggdrasil.FriendsService;
import com.mojang.authlib.yggdrasil.ProfileResult;
import com.mojang.authlib.yggdrasil.YggdrasilAuthenticationService;
import net.minecraft.client.User;
import net.minecraft.core.UUIDUtil;

import java.util.Optional;

public record MinecraftAccountSession(User user, ProfileResult profile, UserApiService api,
                                      UserApiService.UserProperties properties, FriendsService friends) {
    static MinecraftAccountSession offline(YggdrasilAuthenticationService authentication, String name) {
        if (!OfflineAccount.valid(name)) throw new IllegalArgumentException("Invalid offline ID");
        var profile = UUIDUtil.createOfflineProfile(name);
        var user = new User(name, profile.id(), "0", Optional.empty(), Optional.empty());
        return new MinecraftAccountSession(user, new ProfileResult(profile), UserApiService.OFFLINE,
                UserApiService.OFFLINE_PROPERTIES, authentication.createFriendsService(user.getAccessToken()));
    }

    public boolean offline() {
        return api == UserApiService.OFFLINE;
    }

    static MinecraftAccountSession prepare(YggdrasilAuthenticationService authentication,
                                           MinecraftSessionService sessionService, MinecraftTokenAuth.Profile verified)
            throws MinecraftTokenAuth.Rejected {
        var api = authentication.createUserApiService(verified.accessToken());
        var profile = sessionService.fetchProfile(verified.id(), true);
        if (profile == null || !verified.id().equals(profile.profile().id())) {
            throw new MinecraftTokenAuth.Rejected("无法读取 Minecraft 联机资料，请稍后重试");
        }

        UserApiService.UserProperties properties;
        try {
            properties = api.fetchProperties();
        } catch (InvalidCredentialsException failure) {
            throw new MinecraftTokenAuth.Rejected("Minecraft 拒绝此令牌读取联机权限，请重新获取");
        } catch (AuthenticationException failure) {
            throw new MinecraftTokenAuth.Rejected("无法验证 Minecraft 账号权限，请稍后重试");
        }
        var user = new User(profile.profile().name(), verified.id(), verified.accessToken(),
                Optional.empty(), Optional.empty());
        return new MinecraftAccountSession(user, profile, api, properties,
                authentication.createFriendsService(verified.accessToken()));
    }
}
