package cn.leader.module.impl.combat;

import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.value.impl.BoolValue;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;

public final class AutoWeapon extends Module {
    private static final float LEGACY_SHARPNESS_PER_LEVEL = 1.25F;
    private final BoolValue axe = new BoolValue("Axe", true);

    public AutoWeapon() {
        super("AutoWeapon", Category.Combat);
        setDescription("Select the hotbar weapon with the highest fully charged hit damage");
    }

    public void selectWeapon(Inventory inventory) {
        int selected = inventory.getSelectedSlot();
        int bestSlot = selected;
        float bestDamage = 0F;
        double baseDamage = inventory.player.getAttributeBaseValue(Attributes.ATTACK_DAMAGE);

        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty() || !isCandidate(stack)) continue;

            float damage = attackDamage(stack, baseDamage);
            if (damage > bestDamage || (slot == selected && damage == bestDamage)) {
                bestDamage = damage;
                bestSlot = slot;
            }
        }

        if (bestSlot != selected) inventory.setSelectedSlot(bestSlot);
    }

    private static float attackDamage(ItemStack stack, double baseDamage) {
        var attack = new AttributeInstance(Attributes.ATTACK_DAMAGE, ignored -> {});
        attack.setBaseValue(baseDamage);
        stack.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            if (attribute.is(Attributes.ATTACK_DAMAGE)) attack.addOrUpdateTransientModifier(modifier);
        });

        var enchantments = stack.getEnchantments();
        for (var enchantment : enchantments.keySet()) {
            if (!enchantment.is(Enchantments.SHARPNESS)) continue;
            int level = enchantments.getLevel(enchantment);
            return (float) attack.getValue() + level * LEGACY_SHARPNESS_PER_LEVEL;
        }
        return (float) attack.getValue();
    }

    private boolean isCandidate(ItemStack stack) {
        return stack.is(ItemTags.SWORDS) || (axe.getValue()
                && (stack.is(ItemTags.AXES) || stack.is(ItemTags.PICKAXES) || stack.is(ItemTags.SHOVELS)));
    }
}
