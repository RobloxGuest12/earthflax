package com.earthflax.engine;

import com.earthflax.common.world.Material;

import java.util.EnumMap;
import java.util.Map;

/** GPU textures used by the world renderer: shared stud tops plus one tiling side texture per material. */
public final class BlockTextures implements AutoCloseable {

	public final Texture studs;
	private final Map<Material, Texture> sides = new EnumMap<>(Material.class);

	public BlockTextures() {
		int size = ProceduralTextures.SIZE;
		studs = Texture.create(size, size, ProceduralTextures.studs(size), true);
		for (Material m : Material.values()) {
			sides.put(m, Texture.create(size, size, ProceduralTextures.forMaterial(m, size), true));
		}
	}

	public Texture side(Material material) {
		Texture t = sides.get(material == null ? Material.PLASTIC : material);
		return t == null ? sides.get(Material.PLASTIC) : t;
	}

	@Override
	public void close() {
		studs.close();
		for (Texture t : sides.values()) {
			t.close();
		}
		sides.clear();
	}
}
