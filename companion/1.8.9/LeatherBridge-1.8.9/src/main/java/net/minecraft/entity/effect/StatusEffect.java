package net.minecraft.entity.effect;

import net.minecraft.text.Text;

public class StatusEffect {
    public static final StatusEffect[] STATUS_EFFECTS = new StatusEffect[32];
    public StatusEffect value() { return this; }
    public Text getName() { return Text.literal("Effect"); }
    public String getTranslationKey() { return "effect.speed"; }
}
