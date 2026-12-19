package com.earthflax.engine;

import com.earthflax.common.world.Brick;
import com.earthflax.common.world.Material;
import com.earthflax.common.world.WorldData;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;

import java.util.EnumMap;
import java.util.Map;

/**
 * Renders a {@link WorldData}: studded baseplate, optional block terrain and
 * every brick, batched into one mesh per material texture so a whole world
 * costs only a handful of draw calls. Geometry is rebuilt lazily whenever the
 * world revision changes.
 */
public final class WorldRenderer implements AutoCloseable {

	/** World units covered by one texture tile (one tile holds 2x2 studs). */
	public static final float TILE = 2.0f;

	private static final Matrix4f IDENTITY = new Matrix4f();

	private final WorldData world;
	private final ShaderProgram shader;
	private final ShaderProgram shadowShader;
	private final BlockTextures textures;
	private final ShadowMap shadowMap;

	private final Map<Material, Mesh> opaqueSides = new EnumMap<>(Material.class);
	private Mesh opaqueStuds;
	private Mesh waterSides;
	private Mesh waterStuds;
	private int builtRevision = -1;
	private boolean closed;

	public WorldRenderer(WorldData world) {
		this.world = world;
		this.shader = ShaderProgram.fromResource("world");
		this.shadowShader = ShaderProgram.fromResource("shadow");
		this.textures = new BlockTextures();
		this.shadowMap = new ShadowMap();
	}

	public WorldData world() {
		return world;
	}

	public ShaderProgram shader() {
		return shader;
	}

	public ShadowMap shadowMap() {
		return shadowMap;
	}

	public BlockTextures blockTextures() {
		return textures;
	}

	/** Forces geometry to be rebuilt on the next frame (normally detected via the revision counter). */
	public void invalidate() {
		builtRevision = -1;
	}

	/** Computes the fog range for the current world size. */
	public float fogStart() {
		return world.size() * 0.55f;
	}

	public float fogEnd() {
		return world.size() * 1.7f + 70f;
	}

	/** Builds the per-frame render context (lighting from the world's time of day). */
	public RenderContext context(Camera camera, float timeOfDay, boolean shadowsEnabled) {
		return new RenderContext(camera, DayNightCycle.compute(timeOfDay), shadowMap, shadowsEnabled,
			fogStart(), fogEnd());
	}

	/** Renders the shadow pass and the lit world. Clears nothing: the caller clears the default framebuffer. */
	public void render(RenderContext ctx) {
		if (closed) {
			return;
		}
		rebuildIfNeeded();

		if (ctx.shadowsEnabled()) {
			renderShadowPass(ctx);
		}
		renderMainPass(ctx);
		GL20.glUseProgram(0);
	}

	private void renderShadowPass(RenderContext ctx) {
		Camera camera = ctx.camera();
		Vector3f forward = camera.forward();
		Vector3f focus = new Vector3f(camera.position).add(forward.mul(36f));
		// Keep the focus near the ground plane where shadows are readable.
		focus.y = Math.max(-8f, Math.min(32f, focus.y));
		shadowMap.begin(focus, ctx.lighting().towardLight());

		shadowShader.use();
		shadowShader.set("uLightViewProjection", shadowMap.lightViewProjection());
		shadowShader.set("uModel", IDENTITY);
		drawOpaqueGeometry();
		GL20.glUseProgram(0);
		shadowMap.end();
	}

	private void renderMainPass(RenderContext ctx) {
		GL11.glEnable(GL11.GL_DEPTH_TEST);
		GL11.glDepthFunc(GL11.GL_LEQUAL);
		GL11.glDepthMask(true);
		GL11.glEnable(GL11.GL_CULL_FACE);
		GL11.glCullFace(GL11.GL_BACK);
		GL11.glFrontFace(GL11.GL_CCW);
		GL11.glDisable(GL11.GL_BLEND);

		shader.use();
		applyUniforms(shader, ctx, true);
		bindShadowTexture(ctx.shadow());

		GL13.glActiveTexture(GL13.GL_TEXTURE0);
		textures.studs.bind(0);
		if (opaqueStuds != null) {
			opaqueStuds.draw();
		}
		for (Material m : Material.values()) {
			if (m == Material.WATER) {
				continue;
			}
			Mesh mesh = opaqueSides.get(m);
			if (mesh != null && !mesh.isEmpty()) {
				textures.side(m).bind(0);
				mesh.draw();
			}
		}

		// Translucent water last.
		if ((waterStuds != null && !waterStuds.isEmpty()) || (waterSides != null && !waterSides.isEmpty())) {
			GL11.glEnable(GL11.GL_BLEND);
			GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
			GL11.glDepthMask(false);
			shader.set("uAlpha", 0.66f);
			if (waterSides != null && !waterSides.isEmpty()) {
				textures.side(Material.WATER).bind(0);
				waterSides.draw();
			}
			if (waterStuds != null && !waterStuds.isEmpty()) {
				textures.studs.bind(0);
				waterStuds.draw();
			}
			GL11.glDepthMask(true);
			GL11.glDisable(GL11.GL_BLEND);
		}

		GL13.glActiveTexture(GL13.GL_TEXTURE1);
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
		GL13.glActiveTexture(GL13.GL_TEXTURE0);
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
	}

	/** Binds the shadow map on texture unit 1 (unit 0 stays the material texture). */
	public static void bindShadowTexture(ShadowMap shadowMap) {
		GL13.glActiveTexture(GL13.GL_TEXTURE1);
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, shadowMap.depthTexture());
		GL13.glActiveTexture(GL13.GL_TEXTURE0);
	}

	/** Sets every lighting/fog/shadow uniform shared by the world and character shaders. */
	public static void applyUniforms(ShaderProgram sh, RenderContext ctx, boolean receiveShadow) {
		Camera camera = ctx.camera();
		DayNightCycle.Lighting l = ctx.lighting();
		sh.set("uViewProjection", camera.viewProjection());
		sh.set("uModel", IDENTITY);
		sh.set("uTint", 1f, 1f, 1f, 1f);
		sh.set("uLightViewProjection", ctx.shadow().lightViewProjection());
		sh.setVec3("uAmbient", l.ambient());
		sh.setVec3("uLightDir", l.towardLight());
		sh.setVec3("uLightColor", l.lightColor());
		sh.setVec3("uFogColor", l.fogColor());
		sh.setVec3("uCameraPos", camera.position);
		sh.set("uFogStart", ctx.fogStart());
		sh.set("uFogEnd", ctx.fogEnd());
		sh.set("uShadowStrength", l.shadowStrength());
		sh.set("uShadowTexel", ctx.shadow().texelSize());
		sh.set("uAlpha", 1f);
		sh.set("uReceiveShadow", receiveShadow && ctx.shadowsEnabled() ? 1 : 0);
		sh.set("uTexture", 0);
		sh.set("uShadowMap", 1);
	}

	private void drawOpaqueGeometry() {
		if (opaqueStuds != null) {
			opaqueStuds.draw();
		}
		for (Material m : Material.values()) {
			if (m == Material.WATER) {
				continue;
			}
			Mesh mesh = opaqueSides.get(m);
			if (mesh != null) {
				mesh.draw();
			}
		}
	}

	// ------------------------------------------------------------------
	// Geometry rebuild
	// ------------------------------------------------------------------

	private void rebuildIfNeeded() {
		int revision = world.revision();
		if (revision == builtRevision && builtRevision != -1) {
			return;
		}
		disposeGeometry();

		Map<Material, MeshBuilder> sideBuilders = new EnumMap<>(Material.class);
		for (Material m : Material.values()) {
			if (m != Material.WATER) {
				sideBuilders.put(m, new MeshBuilder(512));
			}
		}
		MeshBuilder studs = new MeshBuilder(1024);
		MeshBuilder waterSide = new MeshBuilder(64);
		MeshBuilder waterTop = new MeshBuilder(64);

		buildBaseplate(studs, sideBuilders);
		buildTerrain(studs, sideBuilders);
		buildBricks(studs, sideBuilders, waterSide, waterTop);

		opaqueStuds = studs.isEmpty() ? null : studs.build();
		for (Material m : Material.values()) {
			if (m == Material.WATER) {
				continue;
			}
			MeshBuilder b = sideBuilders.get(m);
			if (b != null && !b.isEmpty()) {
				opaqueSides.put(m, b.build());
			}
		}
		waterSides = waterSide.isEmpty() ? null : waterSide.build();
		waterStuds = waterTop.isEmpty() ? null : waterTop.build();
		builtRevision = revision;
	}

	private void disposeGeometry() {
		if (opaqueStuds != null) {
			opaqueStuds.close();
			opaqueStuds = null;
		}
		for (Mesh mesh : opaqueSides.values()) {
			mesh.close();
		}
		opaqueSides.clear();
		if (waterSides != null) {
			waterSides.close();
			waterSides = null;
		}
		if (waterStuds != null) {
			waterStuds.close();
			waterStuds = null;
		}
	}

	private void buildBaseplate(MeshBuilder studs, Map<Material, MeshBuilder> sideBuilders) {
		float half = world.size() * 0.5f;
		float y0 = -WorldData.BASEPLATE_THICKNESS;
		float y1 = 0f;
		int color = world.baseplateColor();
		// Studded top.
		emitQuad(studs, 0, 1, 0, half, y1, half, half, y1, -half, -half, y1, -half, -half, y1, half,
			color, 1.0f, UV_WORLD_XZ);
		// Sides and underside share the plastic texture.
		MeshBuilder sides = sideBuilders.get(Material.PLASTIC);
		// +X
		emitQuad(sides, 1, 0, 0, half, y0, half, half, y0, -half, half, y1, -half, half, y1, half,
			color, 0.82f, UV_WORLD_ZY);
		// -X
		emitQuad(sides, -1, 0, 0, -half, y0, -half, -half, y0, half, -half, y1, half, -half, y1, -half,
			color, 0.82f, UV_WORLD_ZY);
		// +Z
		emitQuad(sides, 0, 0, 1, -half, y0, half, half, y0, half, half, y1, half, -half, y1, half,
			color, 0.9f, UV_WORLD_XY);
		// -Z
		emitQuad(sides, 0, 0, -1, half, y0, -half, -half, y0, -half, -half, y1, -half, half, y1, -half,
			color, 0.9f, UV_WORLD_XY);
		// Bottom
		emitQuad(sides, 0, -1, 0, -half, y0, -half, half, y0, -half, half, y0, half, -half, y0, half,
			color, 0.55f, UV_WORLD_XZ);
	}

	private void buildTerrain(MeshBuilder studs, Map<Material, MeshBuilder> sideBuilders) {
		if (!world.terrainEnabled()) {
			return;
		}
		int cols = world.terrainColumns();
		float half = world.size() * 0.5f;
		float cell = WorldData.terrainCell();
		MeshBuilder grass = sideBuilders.get(Material.GRASS);
		int topColor = 0x6BA83C;
		int dirtColor = 0x8A6A46;
		for (int cz = 0; cz < cols; cz++) {
			for (int cx = 0; cx < cols; cx++) {
				int h = world.terrainHeight(cx, cz);
				if (h <= 0) {
					continue;
				}
				float x0 = cx * cell - half;
				float x1 = x0 + cell;
				float z0 = cz * cell - half;
				float z1 = z0 + cell;
				// Top (grass texture, flat tint).
				emitQuad(grass, 0, 1, 0, x0, h, z0, x0, h, z1, x1, h, z1, x1, h, z0,
					topColor, 1.0f, UV_WORLD_XZ);
				// +X side
				int nx = cx + 1 < cols ? world.terrainHeight(cx + 1, cz) : 0;
				if (nx < h) {
					emitQuad(grass, 1, 0, 0, x1, nx, z1, x1, nx, z0, x1, h, z0, x1, h, z1,
						dirtColor, 0.92f, UV_WORLD_ZY);
				}
				// -X side
				nx = cx > 0 ? world.terrainHeight(cx - 1, cz) : 0;
				if (nx < h) {
					emitQuad(grass, -1, 0, 0, x0, nx, z0, x0, nx, z1, x0, h, z1, x0, h, z0,
						dirtColor, 0.86f, UV_WORLD_ZY);
				}
				// +Z side
				int nz = cz + 1 < cols ? world.terrainHeight(cx, cz + 1) : 0;
				if (nz < h) {
					emitQuad(grass, 0, 0, 1, x0, nz, z1, x1, nz, z1, x1, h, z1, x0, h, z1,
						dirtColor, 0.95f, UV_WORLD_XY);
				}
				// -Z side
				nz = cz > 0 ? world.terrainHeight(cx, cz - 1) : 0;
				if (nz < h) {
					emitQuad(grass, 0, 0, -1, x1, nz, z0, x0, nz, z0, x0, h, z0, x1, h, z0,
						dirtColor, 0.9f, UV_WORLD_XY);
				}
			}
		}
	}

	private void buildBricks(MeshBuilder studs, Map<Material, MeshBuilder> sideBuilders,
		MeshBuilder waterSide, MeshBuilder waterTop) {
		for (Brick b : world.bricks()) {
			boolean water = b.material() == Material.WATER;
			MeshBuilder sides = water ? waterSide : sideBuilders.get(b.material());
			MeshBuilder top = water ? waterTop : studs;
			if (sides == null) {
				sides = waterSide;
			}
			float hx = b.extentX() * 0.5f;
			float hy = b.sy() * 0.5f;
			float hz = b.extentZ() * 0.5f;
			float x0 = b.x() - hx;
			float x1 = b.x() + hx;
			float y0 = b.y() - hy;
			float y1 = b.y() + hy;
			float z0 = b.z() - hz;
			float z1 = b.z() + hz;
			int c = b.color();
			emitQuad(top, 0, 1, 0, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, c, 1.0f, UV_WORLD_XZ);
			emitQuad(sides, 0, -1, 0, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, c, 0.6f, UV_WORLD_XZ);
			emitQuad(sides, 1, 0, 0, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, c, 0.84f, UV_WORLD_ZY);
			emitQuad(sides, -1, 0, 0, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, c, 0.84f, UV_WORLD_ZY);
			emitQuad(sides, 0, 0, 1, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, c, 0.93f, UV_WORLD_XY);
			emitQuad(sides, 0, 0, -1, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, c, 0.93f, UV_WORLD_XY);
		}
	}

	/** UV mapping choice for a quad. */
	private static final int UV_WORLD_XZ = 0;
	private static final int UV_WORLD_ZY = 1;
	private static final int UV_WORLD_XY = 2;

	private static void emitQuad(MeshBuilder mb, float nx, float ny, float nz,
		float ax, float ay, float az, float bx, float by, float bz,
		float cx, float cy, float cz, float dx, float dy, float dz,
		int color, float shade, int uvMode) {
		int i0 = vertex(mb, ax, ay, az, nx, ny, nz, color, shade, uvMode);
		int i1 = vertex(mb, bx, by, bz, nx, ny, nz, color, shade, uvMode);
		int i2 = vertex(mb, cx, cy, cz, nx, ny, nz, color, shade, uvMode);
		int i3 = vertex(mb, dx, dy, dz, nx, ny, nz, color, shade, uvMode);
		mb.quad(i0, i1, i2, i3);
	}

	private static int vertex(MeshBuilder mb, float x, float y, float z, float nx, float ny, float nz,
		int color, float shade, int uvMode) {
		float u;
		float v;
		switch (uvMode) {
			case UV_WORLD_XZ -> {
				u = x / TILE;
				v = z / TILE;
			}
			case UV_WORLD_ZY -> {
				u = z / TILE;
				v = y / TILE;
			}
			default -> {
				u = x / TILE;
				v = y / TILE;
			}
		}
		return mb.vertex(x, y, z, nx, ny, nz, u, v, color, shade);
	}

	@Override
	public void close() {
		if (closed) {
			return;
		}
		closed = true;
		disposeGeometry();
		shadowMap.close();
		textures.close();
		shadowShader.close();
		shader.close();
	}
}
