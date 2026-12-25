package com.llamalad7.mixinextras.injector.wrapoperation;
import org.spongepowered.asm.mixin.injection.At;
@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface WrapOperation { String[] method(); At[] at(); }
