package cn.leader.ui.hud;

import cn.injection.accessor.GuiAccessor;
import cn.leader.module.impl.movement.Scaffold;
import cn.leader.module.impl.visual.HUD;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.SkiaRender;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.skija.Canvas;

import java.util.Arrays;

/** Draggable Raindrop cards. Empty slots use preview items only while editing the HUD. */
public final class RaindropItems extends Drag {
    public enum Kind {
        EQUIPMENT("Equipment", 0.46F, 0.88F),
        MATERIALS("Materials", 0.50F, 0.356F),
        BLOCKS("Blocks", 0.50F, 0.573F);

        final String label;
        final float x, y;

        Kind(String label, float x, float y) {
            this.label = label;
            this.x = x;
            this.y = y;
        }
    }

    private static final EquipmentSlot[] SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND
    };
    private record Material(String label, Item item, int previewCount) {}
    private static final Material[] MATERIALS = {
            new Material("Diamond", Items.DIAMOND, 8), new Material("Gold Ingot", Items.GOLD_INGOT, 16),
            new Material("Iron Ingot", Items.IRON_INGOT, 32), new Material("Emerald", Items.EMERALD, 4)
    };

    public static BoolValue[] materialOptions() {
        return Arrays.stream(MATERIALS).map(material -> new BoolValue(material.label(), true)).toArray(BoolValue[]::new);
    }
    private final int[] counts = new int[MATERIALS.length];
    private final ItemStack[] icons = new ItemStack[MATERIALS.length];
    private final Kind kind;
    private ItemStack[] examples;

    public RaindropItems(Kind kind) {
        super(kind.label);
        this.kind = kind;
        percentX = kind.x;
        percentY = kind.y;
        width = height = 0F;
    }

    @Override
    protected float horizontalAnchor() {
        return 0.5F;
    }

    public boolean canDisplay() {
        return kind != Kind.BLOCKS || getModule(Scaffold.class).isEnabled();
    }

    @Override
    public void render(Canvas canvas) {
        width = height = 0F;
        if (!canDisplay()) return;
        boolean editing = mc.gui.screen() instanceof ChatScreen;
        if (!editing && (mc.gui.screen() != null || mc.player.isSpectator())) return;
        switch (kind) {
            case EQUIPMENT -> drawEquipment(canvas, editing);
            case MATERIALS -> drawMaterials(canvas, editing);
            case BLOCKS -> drawBlocks(canvas);
        }
    }

    private void panel(Canvas canvas, float w, float h) {
        width = w;
        height = h;
        fitToScreen();
        ColdMist.panel(canvas, getLeft(), renderY, width, height, 1F);
    }

    private void drawEquipment(Canvas canvas, boolean editing) {
        boolean equipped = false;
        for (var slot : SLOTS) {
            ItemStack stack = mc.player.getItemBySlot(slot);
            if (!stack.isEmpty() && (slot != EquipmentSlot.MAINHAND || stack.isDamageableItem())) {
                equipped = true;
                break;
            }
        }
        if (!equipped && !editing) return;
        if (!equipped && examples == null) {
            examples = new ItemStack[]{new ItemStack(Items.IRON_HELMET), new ItemStack(Items.IRON_CHESTPLATE),
                    new ItemStack(Items.IRON_LEGGINGS), new ItemStack(Items.IRON_BOOTS), new ItemStack(Items.DIAMOND_PICKAXE)};
        }
        panel(canvas, 76F, 20F);
        var graphics = graphics();
        for (int i = 0; i < SLOTS.length; i++) {
            ItemStack stack = equipped ? mc.player.getItemBySlot(SLOTS[i]) : examples[i];
            if (stack.isEmpty()) continue;
            float x = getLeft() + 5F + i * 14F;
            item(graphics, stack, x, renderY + 3.5F, 9.5F, null);
            if (!stack.isDamageableItem()) continue;
            float remaining = Math.clamp(1F - (float) stack.getDamageValue() / Math.max(1, stack.getMaxDamage()), 0F, 1F);
            SkiaRender.rect(canvas, x, renderY + 14F, 9F, 1.2F, 0x9C0C1928);
            SkiaRender.rect(canvas, x, renderY + 14F, 9F * remaining, 1F, 0xFF000000 | stack.getBarColor());
        }
    }

    private void drawMaterials(Canvas canvas, boolean editing) {
        var selected = getModule(HUD.class).resources.getValues();
        int visible = 0;
        for (int i = 0; i < counts.length; i++) {
            counts[i] = 0;
            if (!selected.get(i).getValue()) continue;
            for (var stack : mc.player.getInventory().getNonEquipmentItems()) {
                if (stack.is(MATERIALS[i].item())) counts[i] += stack.getCount();
            }
            if (counts[i] > 0) visible++;
        }
        if (editing && visible == 0) {
            for (int i = 0; i < counts.length; i++) {
                if (!selected.get(i).getValue()) continue;
                counts[i] = MATERIALS[i].previewCount();
                visible++;
            }
        }
        if (visible == 0) return;
        panel(canvas, 10F + visible * 14F, 20F);
        var graphics = graphics();
        float x = getLeft() + 5F;
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] == 0) continue;
            if (icons[i] == null) icons[i] = new ItemStack(MATERIALS[i].item());
            item(graphics, icons[i], x, renderY + 4F, 10.5F, Integer.toString(counts[i]));
            x += 14F;
        }
    }

    private void drawBlocks(Canvas canvas) {
        int count = 0;
        for (var stack : mc.player.getInventory().getNonEquipmentItems()) {
            if (stack.getItem() instanceof BlockItem) count += stack.getCount();
        }
        panel(canvas, 94F, 25F);
        int color = count == 0 ? RaindropGlass.ROSE : count < 16 ? RaindropGlass.GOLD : RaindropGlass.MINT;
        var font = Fonts.medium(5.6F);
        String number = Integer.toString(count);
        font.drawStringCenteredY(canvas, "Blocks", getLeft() + 6F, renderY + 8F, RaindropGlass.TEXT, false);
        font.drawStringCenteredY(canvas, number, getLeft() + width - 6F - font.getStringWidth(number),
                renderY + 8F, color, false);
        String label = count == 0 ? "No blocks" : count / 64 + " × 64  +  " + count % 64;
        Fonts.regular(4.8F).drawStringCenteredY(canvas, label, getLeft() + 6F, renderY + 14F, RaindropGlass.SUBTITLE, false);
        SkiaRender.rect(canvas, getLeft() + 6F, renderY + 19F, width - 12F, 1.1F, 0x7D09132B);
        SkiaRender.rect(canvas, getLeft() + 6F, renderY + 19F, (width - 12F) * Math.min(1F, count / 64F), 1.1F, color);
    }

    private static GuiGraphicsExtractor graphics() {
        return new GuiGraphicsExtractor(mc, ((GuiAccessor) (Object) mc.gui).clientbase$getGuiRenderState(),
                mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
    }

    private void item(GuiGraphicsExtractor graphics, ItemStack stack, float x, float y, float size, String count) {
        graphics.pose().pushMatrix();
        try {
            graphics.pose().scale(drawingScale()).translate(x, y).scale(size / 16F);
            graphics.item(stack, 0, 0);
            if (count != null) graphics.itemDecorations(mc.font, stack, 0, 0, count);
        } finally {
            graphics.pose().popMatrix();
        }
    }
}
