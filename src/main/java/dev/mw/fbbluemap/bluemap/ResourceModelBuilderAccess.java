package dev.mw.fbbluemap.bluemap;

import dev.mw.fbbluemap.mesh.MeshEmitter;

/** Added to BlueMap's ResourceModelBuilder (by ResourceModelBuilderMixin) */
public interface ResourceModelBuilderAccess
{
    /** Draws triangles with the builder's resource pack, textures and render settings */
    MeshEmitter fbbluemap$emitter();
}
