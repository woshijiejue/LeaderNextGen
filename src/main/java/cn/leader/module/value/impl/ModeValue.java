package cn.leader.module.value.impl;

import cn.leader.module.value.Value;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

public final class ModeValue extends Value {
    private final String[] modes;
    private final Map<String, String> aliases = new HashMap<>();
    private String value;
    private Runnable changeListener;

    public ModeValue(String name, String defaultValue, Supplier<Boolean> visible, String... modes) {
        super(name, visible);
        this.modes = modes;
        this.value = defaultValue;
    }

    public ModeValue(String name, String defaultValue, String... modes) {
        this(name, defaultValue, () -> true, modes);
    }

    public boolean is(String mode) {
        return this.value.equalsIgnoreCase(mode);
    }

    public ModeValue withAlias(String alias, String target) {
        if (alias == null || target == null) return this;
        Arrays.stream(this.modes).filter(mode -> mode.equalsIgnoreCase(target)).findFirst()
                .ifPresent(mode -> this.aliases.put(alias.toLowerCase(Locale.ROOT), mode));
        return this;
    }

    public void setValue(String mode) {
        if (mode == null) return;
        String selected = this.aliases.getOrDefault(mode.toLowerCase(Locale.ROOT), mode);
        Arrays.stream(this.modes)
                .filter(m -> m.equalsIgnoreCase(selected))
                .findFirst()
                .ifPresent(m -> {
                    if (m.equals(this.value)) return;
                    this.value = m;
                    if (changeListener != null) changeListener.run();
                });
    }

    public void onChange(Runnable listener) {
        changeListener = listener;
    }

    public String[] getModes() {
        return this.modes;
    }

    public String getValue() {
        return this.value;
    }

}
