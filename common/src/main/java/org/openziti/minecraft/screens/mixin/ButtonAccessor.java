package org.openziti.minecraft.screens.mixin;

import net.minecraft.client.gui.components.Button;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Presses a button in code. {@code Button.onPress()} takes an input event from 1.21.9; its handler does not. */
@Mixin(Button.class)
public interface ButtonAccessor {
    @Accessor("onPress")
    Button.OnPress openziti$onPress();
}
