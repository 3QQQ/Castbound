package dev.forgebound.compat.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.Optional;

@Pseudo
@Mixin(targets = "dev.shadowsoffire.apothic_attributes.ALConfig", remap = false)
interface ApothicProtectionConfigAccess {
    @Invoker("getProtExpr")
    static Optional<?> forgebound$protectionExpression() {
        throw new AssertionError();
    }
}
