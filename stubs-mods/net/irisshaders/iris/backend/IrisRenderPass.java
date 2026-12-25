package net.irisshaders.iris.backend;
public interface IrisRenderPass extends AutoCloseable { void drawIndexed(int count, int instances, int first, int offset, int firstInstance); }
