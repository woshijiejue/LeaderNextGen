package cn.leader.config.impl;

import cn.leader.ui.hud.Drag;
import com.google.gson.*;
import cn.leader.Client;
import cn.leader.config.Config;
import cn.leader.module.Module;
import cn.leader.module.impl.visual.HUD;
import cn.leader.module.value.Value;
import cn.leader.module.value.impl.*;

import java.io.FileReader;
import java.io.PrintWriter;

public final class ModuleConfig extends Config {
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    public ModuleConfig() {
        this("Default");
    }

    public ModuleConfig(final String name) {
        super(name);
    }

    @Override
    public void save() {
        try {
            final JsonObject jsonObject = new JsonObject();

            for (final Module module : instance.getModuleManager().getModuleMap().values()) {
                final JsonObject moduleObject = new JsonObject();
                moduleObject.addProperty("enabled", module.isEnabled());
                moduleObject.addProperty("key", module.getKey());

                if (module instanceof Drag drag) {
                    moduleObject.addProperty("percentX", drag.percentX);
                    moduleObject.addProperty("percentY", drag.percentY);
                }
                if (module instanceof HUD hud) {
                    JsonObject layout = new JsonObject();
                    for (var item : hud.raindropItems) {
                        JsonObject position = new JsonObject();
                        position.addProperty("percentX", item.percentX);
                        position.addProperty("percentY", item.percentY);
                        layout.add(item.getName(), position);
                    }
                    moduleObject.add("raindropLayout", layout);
                }

                if (!module.getValues().isEmpty()) {
                    moduleObject.add("values", this.serializeValues(module));
                }
                jsonObject.add(module.getName(), moduleObject);
            }

            try (final PrintWriter writer = new PrintWriter(this.getFile())) {
                writer.println(this.gson.toJson(jsonObject));
            }
        } catch (final Exception exception) {
            Client.logger.debug("Failed to save config: {}. Error: {}", this.getName(), exception.getMessage());
        }
    }

    @Override
    public void load() {
        if (!this.getFile().exists()) {
            return;
        }

        try (final FileReader fileReader = new FileReader(this.getFile())) {
            final JsonElement jsonElement = JsonParser.parseReader(fileReader);
            if (jsonElement == null || !jsonElement.isJsonObject()) {
                return;
            }
            final JsonObject jsonObject = jsonElement.getAsJsonObject();

            for (final Module module : instance.getModuleManager().getModuleMap().values()) {
                if (!jsonObject.has(module.getName())) {
                    continue;
                }

                final JsonObject moduleObject = jsonObject.getAsJsonObject(module.getName());
                this.deserializeModule(module, moduleObject);
            }
        } catch (final Exception exception) {
            Client.logger.debug("Failed to load config: {}. Error: {}", this.getName(), exception.getMessage());
        }
    }

    private JsonObject serializeValues(final Module module) {
        final JsonObject valuesObject = new JsonObject();
        for (final Value value : module.getValues()) {
            switch (value) {
                case BoolValue bool -> valuesObject.addProperty(bool.getName(), bool.getValue());
                case NumberValue num -> valuesObject.addProperty(num.getName(), num.getValue());
                case ModeValue mode -> valuesObject.addProperty(mode.getName(), mode.getValue());
                case ColorValue color -> valuesObject.addProperty(color.getName(), color.getValue().getRGB());
                case MultiBoolValue multi -> {
                    final JsonObject multiObject = new JsonObject();
                    for (final BoolValue child : multi.getValues()) {
                        multiObject.addProperty(child.getName(), child.getValue());
                    }
                    valuesObject.add(multi.getName(), multiObject);
                }
                default -> {}
            }
        }
        return valuesObject;
    }

    private static void loadPosition(Drag drag, JsonObject position) {
        if (position.has("percentX")) drag.percentX = position.get("percentX").getAsFloat();
        if (position.has("percentY")) drag.percentY = position.get("percentY").getAsFloat();
    }

    private void deserializeModule(final Module module, final JsonObject moduleObject) {
        if (moduleObject.has("enabled")) {
            final boolean shouldEnable = moduleObject.get("enabled").getAsBoolean();
            module.setEnabled(shouldEnable);
        }

        if (moduleObject.has("key")) {
            module.setKey(moduleObject.get("key").getAsInt());
        }

        if (module instanceof Drag drag) loadPosition(drag, moduleObject);
        if (module instanceof HUD hud && moduleObject.get("raindropLayout") instanceof JsonObject layout) {
            for (var item : hud.raindropItems) {
                if (layout.get(item.getName()) instanceof JsonObject pos) loadPosition(item, pos);
            }
        }

        if (moduleObject.has("values") && !module.getValues().isEmpty()) {
            final JsonObject valuesObject = moduleObject.getAsJsonObject("values");
            for (final Value value : module.getValues()) {
                if (!valuesObject.has(value.getName())) {
                    continue;
                }
                final JsonElement element = valuesObject.get(value.getName());
                try {
                    switch (value) {
                        case BoolValue bool -> bool.setValue(element.getAsBoolean());
                        case NumberValue num -> num.setValue(element.getAsFloat());
                        case ModeValue mode -> mode.setValue(element.getAsString());
                        case ColorValue color -> color.setValue(new java.awt.Color(element.getAsInt()));
                        case MultiBoolValue multi when element.isJsonObject() -> {
                            final JsonObject multiObject = element.getAsJsonObject();
                            for (final BoolValue child : multi.getValues()) {
                                if (multiObject.has(child.getName())) {
                                    child.setValue(multiObject.get(child.getName()).getAsBoolean());
                                }
                            }
                        }
                        default -> {}
                    }
                } catch (final Exception exception) {
                    Client.logger.debug("Failed to load value {}: {}", value.getName(), exception.getMessage());
                }
            }
        }
    }

}
