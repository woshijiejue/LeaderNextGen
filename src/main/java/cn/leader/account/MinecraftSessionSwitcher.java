package cn.leader.account;

import com.mojang.authlib.yggdrasil.YggdrasilAuthenticationService;

public interface MinecraftSessionSwitcher {
    boolean leader$canSwitchAccount(boolean offline);

    YggdrasilAuthenticationService leader$authenticationService();

    boolean leader$switchAccount(MinecraftAccountSession session);
}
