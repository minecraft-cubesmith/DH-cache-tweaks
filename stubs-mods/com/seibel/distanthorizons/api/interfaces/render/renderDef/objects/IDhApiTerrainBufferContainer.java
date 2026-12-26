package com.seibel.distanthorizons.api.interfaces.render.renderDef.objects;
public interface IDhApiTerrainBufferContainer { IDhApiVertexBufferWrapper[] getVboOpaqueWrappers(); IDhApiVertexBufferWrapper[] getVboWithoutSsaoWrappers(); IDhApiVertexBufferWrapper[] getVboTransparentWrappers(); byte getDetailLevel(); com.seibel.distanthorizons.api.objects.math.DhApiVec3i getMinCornerBlockPos(); }
