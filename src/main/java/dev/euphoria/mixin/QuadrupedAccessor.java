package dev.euphoria.mixin;

import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.QuadrupedEntityModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(QuadrupedEntityModel.class)
public interface QuadrupedAccessor {
    @Accessor("rightHindLeg") ModelPart euphoria$rightHind();
    @Accessor("leftHindLeg") ModelPart euphoria$leftHind();
    @Accessor("rightFrontLeg") ModelPart euphoria$rightFront();
    @Accessor("leftFrontLeg") ModelPart euphoria$leftFront();
}
