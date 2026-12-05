package cn.leader.module.impl.client;

import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.ui.music.CloudMusic;
import cn.leader.ui.music.MusicPage;
import cn.leader.ui.music.MusicScreen;

public final class NetEaseMusic extends Module {
    public final ModeValue playOrder = new ModeValue("播放模式", "顺序播放", "顺序播放", "单曲循环", "随机播放");
    public final NumberValue volume = new NumberValue("音量", 100, 0, 100, 1);

    public NetEaseMusic() {
        super("网易云音乐", Category.Client);
        setDescription("打开网易云音乐播放器");
    }

    @Override
    public void onEnable() {
        setEnabled(false);
        if (mc.player != null && mc.level != null && !(mc.gui.screen() instanceof MusicPage)) {
            CloudMusic.setOrder(playOrder.getValue());
            CloudMusic.setVolume(volume.getValue().intValue());
            mc.setScreenAndShow(new MusicScreen(mc.gui.screen()));
        }
    }
}
