package cn.leader.ui.clickgui.components;

import cn.leader.module.value.Value;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ColorValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.MultiBoolValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.ui.clickgui.components.impl.BoolComponent;
import cn.leader.ui.clickgui.components.impl.ColorComponent;
import cn.leader.ui.clickgui.components.impl.ModeComponent;
import cn.leader.ui.clickgui.components.impl.MultiBoolComponent;
import cn.leader.ui.clickgui.components.impl.NumberComponent;
import org.jetbrains.skija.Canvas;

import java.util.List;
import java.util.Objects;

public abstract class ValueComponent {
    private final Value value;
    protected float lastHeight = 17.0F;

    protected ValueComponent(Value value) {
        this.value = value;
    }

    public static List<ValueComponent> createAll(List<Value> values) {
        return values.stream().map(ValueComponent::create).filter(Objects::nonNull).toList();
    }

    private static ValueComponent create(Value value) {
        return switch (value) {
            case BoolValue bool -> new BoolComponent(bool);
            case ColorValue color -> new ColorComponent(color);
            case ModeValue mode -> new ModeComponent(mode);
            case MultiBoolValue multi -> new MultiBoolComponent(multi);
            case NumberValue number -> new NumberComponent(number);
            default -> null;
        };
    }

    public abstract float render(Canvas canvas, float mouseX, float mouseY, float x, float y, float width, float alpha);

    public abstract void mouseClicked(float mouseX, float mouseY, int button, float x, float y, float width);

    public void mouseReleased(float mouseX, float mouseY, int button) {
    }

    public boolean isDragging() {
        return false;
    }

    protected boolean hovered(float mouseX, float mouseY, float x, float y, float width, float height) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
    }

    public float getHeight() {
        return lastHeight;
    }

    public Value getValue() {
        return value;
    }
}
