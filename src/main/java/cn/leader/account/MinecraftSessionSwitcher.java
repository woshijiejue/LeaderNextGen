package cn.leader.account;

import com.mojang.authlib.yggdrasil.YggdrasilAuthenticationService;

public interface MinecraftSessionSwitcher {
    boolean leader$canSwitchAccount();

    YggdrasilAuthenticationService leader$authenticationService();

    boolean leader$switchAccount(MinecraftAccountSession session);
}
