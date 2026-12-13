package cn.leader.ui.hud;

import cn.leader.Client;
import cn.leader.util.render.RaindropTheme;
import org.jetbrains.skija.Canvas;

public interface RaindropContainer {
    void leaderDrawGlass(Canvas canvas);

    static boolean active() {
        return RaindropTheme.active() && Client.instance.getSkiaManager() != null
                && Client.instance.getSkiaManager().skia.isAvailable();
    }
}
