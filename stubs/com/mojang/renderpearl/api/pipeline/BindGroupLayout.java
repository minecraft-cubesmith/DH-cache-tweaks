package com.mojang.renderpearl.api.pipeline;
public final class BindGroupLayout { public static native Builder builder(); public static class Builder { public native Builder withUniform(String n, UniformType t); public native BindGroupLayout build(); } }
