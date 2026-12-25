package com.mojang.renderpearl.api.pipeline;
public class RenderPassLayout { public static native Builder builder(String n); public native Subpass subpass(int i); public static final class Subpass { }
  public static class Builder { public native RenderPassLayout build(); public native Attachment withAttachment(com.mojang.renderpearl.api.GpuFormat f); public native Subpass withSubpass(String n); public static final class Attachment { }
    public class Subpass { public native Subpass withColorAttachment(Attachment a); public native Subpass withDepthAttachment(Attachment a); } } }
