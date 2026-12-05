package cn.leader.module;

import cn.leader.Client;
import cn.leader.module.impl.visual.Notifications;
import cn.leader.module.value.Value;
import cn.leader.util.IMinecraft;
import cn.leader.util.animation.Easing;
import cn.leader.util.animation.EasingAnimation;

import java.util.ArrayList;
import java.util.List;

public abstract class Module implements IMinecraft {
    private final EasingAnimation animation = new EasingAnimation(Easing.EASE_OUT_QUART, 300);
    private final List<Value> values = new ArrayList<>();
    private final String name;
    private final Category category;
    private String suffix = "";
    private String description = "";
    private boolean enabled;
    private boolean hidden;
    private int key = -1;

    public Module(String name, Category category) {
        this.name = name;
        this.category = category;
    }

    public void toggle() {
        boolean requested = !isEnabled();
        setEnabled(requested);
        if (isEnabled() == requested && instance.getModuleManager() != null) {
            var notifications = getModule(Notifications.class);
            if (notifications != null && notifications.isEnabled() && notifications != this) {
                notifications.showToggle(this);
            }
        }
    }

    public void setEnabled(boolean enabled) {
        if (this.enabled != enabled) {
            this.enabled = enabled;
            if (enabled) {
                enable();
            } else {
                disable();
            }
        }
    }

    public <T extends Module> T getModule(Class<T> clazz) {
        return instance.getModuleManager().getModule(clazz);
    }

    private void enable() {
        instance.getEventManager().register(this);

        try {
            onEnable();
        } catch (Exception e) {
            Client.logger.debug(e.getMessage());
        }
    }

    private void disable() {
        instance.getEventManager().unregister(this);

        try {
            onDisable();
        } catch (Exception e) {
            Client.logger.debug(e.getMessage());
        }
    }

    public void onEnable() {}
    public void onDisable() {}

    public String getName() {
        return this.name;
    }

    public Category getCategory() {
        return this.category;
    }

    public String getSuffix() {
        return this.suffix;
    }

    public void setSuffix(String value) {
        this.suffix = value;
    }

    public String getDescription() {
        return this.description;
    }

    public void setDescription(String value) {
        this.description = value;
    }

    public boolean isHidden() {
        return this.hidden;
    }

    public void setHidden(boolean value) {
        this.hidden = value;
    }

    public int getKey() {
        return this.key;
    }

    public void setKey(int value) {
        this.key = value;
    }

    public List<Value> getValues() {
        return this.values;
    }

    public EasingAnimation getAnimation() {
        return this.animation;
    }

    public boolean isEnabled() {
        return this.enabled;
    }
}
