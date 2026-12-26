package net.irisshaders.iris.compat.dh;
public class IrisDhVertexBuffer implements com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.IDhApiVertexBufferWrapper, io.github.horizoncache.Uploads { public int count; public int upload; public IrisDhVertexBuffer(int c) { count = c; } public int getVertexCount() { return count; } public int horizoncache$upload() { return upload; } }
