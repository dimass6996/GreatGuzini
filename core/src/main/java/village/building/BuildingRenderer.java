package village.building;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.FloatArray;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class BuildingRenderer implements AutoCloseable {
    private static final Matrix4 IDENTITY = new Matrix4();
    private static final int PALETTE_WIDTH = 512;
    private static final int SHADOW_SIZE = 2048;
    private static final int MAX_IMAGE_BYTES = 1024 * 1024;
    private static final int MAX_IMAGE_SIDE = 512;
    static final Vector3 TOWARD_SUN = new Vector3(-.50f, .84f, -.58f).nor();

    private record Style(String finish, String slot) {}
    private record Motion(BuildingAssembler.Placed part, Mesh mesh) {}

    static final class RenderBuilding implements AutoCloseable {
        private record PaletteTexture(Pixmap data, Texture texture) implements AutoCloseable {
            @Override public void close() {
                texture.dispose();
                data.dispose();
            }
        }

        final BoundingBox bounds = new BoundingBox().inf();
        private final Map<Style, Integer> styles = new LinkedHashMap<>();
        private final List<Motion> moving = new ArrayList<>();
        private final float[] zone = new float[BuildingValidator.GRAPHIC_LIMIT * 4];
        private final float[] basis = new float[zone.length];
        private final float[] ink = new float[zone.length];
        private final float[] repeat = new float[BuildingValidator.GRAPHIC_LIMIT];
        private PaletteTexture palette;
        private Mesh staticMesh;
        private Mesh translucent;
        private Texture image;
        private String imageHash = "";
        private int layerCount;
        int triangles;
        long geometryBytes;

        private int style(String finish, String slot) {
            return styles.computeIfAbsent(new Style(finish, slot), key -> {
                if (styles.size() >= PALETTE_WIDTH) throw new IllegalStateException("Exceeded style palette");
                return styles.size();
            });
        }

        private void initPalette() {
            Pixmap source = new Pixmap(PALETTE_WIDTH, 1, Pixmap.Format.RGBA8888);
            source.setBlending(Pixmap.Blending.None);
            palette = new PaletteTexture(source, new Texture(source));
        }

        /** Geometry and instance transforms stay intact during painting. */
        void paint(BuildingAppearance appearance, Path textureFolder) {
            styles.forEach((style, index) -> {
                BuildingMaterialDefinition definition = appearance.material(style.finish, style.slot);
                Color color = Color.valueOf(definition.color);
                int rgba = (Color.rgba8888(color) & 0xFFFFFF00) | definition.pattern.ordinal();
                palette.data.drawPixel(index, 0, rgba);
            });
            palette.texture.draw(palette.data, 0, 0);
            String hash = "";
            layerCount = appearance.graphics.size();
            for (int i = 0; i < layerCount; i++) {
                var clip = appearance.graphics.get(i);
                int k = i * 4;
                zone[k] = clip.u;
                zone[k + 1] = clip.v;
                zone[k + 2] = clip.width;
                zone[k + 3] = clip.height;
                basis[k] = (float) Math.cos(clip.rotation);
                basis[k + 1] = (float) Math.sin(clip.rotation);
                basis[k + 2] = clip.side;
                basis[k + 3] = clip.plane;
                Color color = Color.valueOf(clip.color);
                ink[k] = color.r;
                ink[k + 1] = color.g;
                ink[k + 2] = color.b;
                ink[k + 3] = clip.shape.ordinal();
                repeat[i] = clip.repeat;
                if (clip.shape == FacadeGraphicLayer.Shape.IMAGE) hash = clip.textureHash;
            }
            if (!hash.equals(imageHash)) {
                Texture replacement = hash.isEmpty() ? null : readImage(textureFolder, hash);
                if (image != null) image.dispose();
                image = replacement;
                imageHash = hash;
            }
        }

        private static Texture readImage(Path textureFolder, String hash) {
            if (!hash.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Invalid facade texture ID");
            Path path = textureFolder.resolve(hash + ".png");
            try {
                long size = Files.size(path);
                if (size < 33 || size > MAX_IMAGE_BYTES) throw new IllegalArgumentException("Facade PNG size limit");
                byte[] bytes = Files.readAllBytes(path);
                ByteBuffer header = ByteBuffer.wrap(bytes);
                int width = header.getInt(16), height = header.getInt(20);
                long signature = header.getLong(0);
                if (signature != 0x89504E470D0A1A0AL || header.getInt(12) != 0x49484452
                    || width < 1 || height < 1 || width > MAX_IMAGE_SIDE || height > MAX_IMAGE_SIDE
                    || !hash.equals(java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)))) {
                    throw new IllegalArgumentException("Facade texture does not match hash or PNG dimensions");
                }
                Pixmap pixels = new Pixmap(bytes, 0, bytes.length);
                try {
                    Texture result = new Texture(pixels);
                    result.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
                    return result;
                } finally {
                    pixels.dispose();
                }
            } catch (IOException | java.security.NoSuchAlgorithmException error) {
                throw new IllegalArgumentException("Cannot load facade texture " + hash, error);
            }
        }

        private Mesh capture(FloatArray triangles) {
            int vertices = triangles.size / BuildingMeshes.FLOATS;
            this.triangles += vertices / 3;
            geometryBytes += (long) triangles.size * Float.BYTES;
            return BuildingMeshes.upload(triangles);
        }

        @Override public void close() {
            if (staticMesh != null) staticMesh.dispose();
            if (translucent != null) translucent.dispose();
            moving.forEach(motion -> motion.mesh.dispose());
            if (palette != null) palette.close();
            if (image != null) image.dispose();
        }
    }

    private final BuildingMeshes cache = new BuildingMeshes();
    private final ShaderProgram color = shader("building-kit");
    private final ShaderProgram shadow = shader("building-shadow");
    private final OrthographicCamera sunCamera = new OrthographicCamera(49, 49);
    private final FrameBuffer shadowBuffer = new FrameBuffer(Pixmap.Format.RGBA8888, SHADOW_SIZE, SHADOW_SIZE, true);
    private final Path textureFolder;
    private final Texture blankImage;
    private RoomLight roomLight;
    private float artMaterialScale;
    void roomLight(RoomLight light) { roomLight=light; }
    void artMaterialScale(float scale) { artMaterialScale=scale; }

    private int submittedTriangles;

    BuildingRenderer(Path directory) {
        this.textureFolder = directory.resolve("textures");
        shadowBuffer.getColorBufferTexture().setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        Pixmap pixel = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        pixel.setColor(Color.WHITE);
        pixel.fill();
        blankImage = new Texture(pixel);
        pixel.dispose();
    }

    private static ShaderProgram shader(String name) {
        var result = new ShaderProgram(Gdx.files.classpath("shaders/" + name + ".vert"),
            Gdx.files.classpath("shaders/" + name + ".frag"));
        if (!result.isCompiled()) throw new IllegalStateException(result.getLog());
        return result;
    }

    RenderBuilding build(List<BuildingAssembler.Placed> parts, BuildingAppearance appearance) {
        RenderBuilding room = new RenderBuilding();
        FloatArray opaque = new FloatArray();
        FloatArray glass = new FloatArray();
        try {
            for (var placed : parts) {
                var instance = placed.instance();
                var definition = placed.definition();
                var bounds = placed.worldBox(definition.bounds());
                room.bounds.ext(bounds.minX(), bounds.minY(), bounds.minZ()).ext(bounds.maxX(), bounds.maxY(), bounds.maxZ());
                boolean movable = definition.movement() != BuildingPartDefinition.Movement.STATIC;
                Matrix4 world = movable ? IDENTITY : placed.transform();
                FloatArray detached = movable ? new FloatArray() : null;
                for (var surface : cache.geometry(definition)) {
                    FloatArray target = movable ? detached : surface.slot().equals("glass") ? glass : opaque;
                    int front = room.style(instance.finish, surface.slot());
                    int back = instance.reverseFinish.isEmpty() ? front : room.style(instance.reverseFinish, surface.slot());
                    BuildingMeshes.append(target, surface, world, front, back);
                }
                if (detached != null) room.moving.add(new Motion(placed, room.capture(detached)));
            }
            room.staticMesh = room.capture(opaque);
            room.translucent = room.capture(glass);
            room.initPalette();
            room.paint(appearance, textureFolder);
            return room;
        } catch (RuntimeException error) {
            room.close();
            throw error;
        }
    }

    RenderBuilding terrain(BuildingAssembler.Ground ground, float centerX, float centerZ, boolean landscaped) {
        RenderBuilding surface = new RenderBuilding();
        int grass = surface.style("", "wallExterior"), path = surface.style("", "floor");
        var appearance = new BuildingAppearance();
        appearance.slots.put("wallExterior", new BuildingMaterialDefinition(BuildingMaterialDefinition.Pattern.MATTE, landscaped ? "a2ae77" : "c5cabb"));
        appearance.slots.put("floor", new BuildingMaterialDefinition(BuildingMaterialDefinition.Pattern.PAVING, "babbad"));
        FloatArray vertices = new FloatArray();
        int size = 75;
        for (int z = -size; z < size; z++) {
            for (int x = -size; x < size; x++) {
                float ax = x + centerX, az = z + centerZ;
                boolean paving = landscaped && ((ax >= 5 && ax < 8 && az >= -22 && az < -1)
                    || (ax >= 6 && ax < 13 && az >= -5 && az < -2));
                terrainVertex(vertices, ground, ax, az, paving ? path : grass);
                terrainVertex(vertices, ground, ax, az + 1, paving ? path : grass);
                terrainVertex(vertices, ground, ax + 1, az, paving ? path : grass);
                terrainVertex(vertices, ground, ax + 1, az, paving ? path : grass);
                terrainVertex(vertices, ground, ax, az + 1, paving ? path : grass);
                terrainVertex(vertices, ground, ax + 1, az + 1, paving ? path : grass);
            }
        }
        surface.staticMesh = surface.capture(vertices);
        surface.initPalette();
        surface.paint(appearance, textureFolder);
        return surface;
    }

    private static void terrainVertex(FloatArray vertices, BuildingAssembler.Ground ground, float x, float z, int style) {
        Vector3 n = new Vector3(ground.height(x - .1f, z) - ground.height(x + .1f, z), .2f,
            ground.height(x, z - .1f) - ground.height(x, z + .1f)).nor();
        BuildingMeshes.vertex(vertices, new Vector3(x, ground.height(x, z), z), n, style, 0);
    }

    void paint(RenderBuilding building, BuildingAppearance appearance) {
        building.paint(appearance, textureFolder);
    }

    void shadows(RenderBuilding building, RenderBuilding ground, Vector3 focus, float extent) {
        sunCamera.viewportWidth = extent;
        sunCamera.viewportHeight = extent;
        sunCamera.position.set(focus).mulAdd(TOWARD_SUN, 38);
        sunCamera.up.set(Vector3.Y);
        sunCamera.lookAt(focus);
        sunCamera.near = .1f;
        sunCamera.far = 102;
        sunCamera.update();
        shadowBuffer.begin();
        try {
            Gdx.gl.glClearColor(1, 1, 1, 1);
            Gdx.gl.glDepthMask(true);
            Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
            Gdx.gl.glDisable(GL20.GL_BLEND);
            Gdx.gl.glDisable(GL20.GL_CULL_FACE);
            Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT | GL20.GL_DEPTH_BUFFER_BIT);
            shadow.bind();
            shadow.setUniformMatrix("u_camera", sunCamera.combined);
            draw(shadow, ground.staticMesh, IDENTITY);
            draw(shadow, building.staticMesh, IDENTITY);
            for (Motion item : building.moving) draw(shadow, item.mesh, item.part.transform());
        } finally {
            shadowBuffer.end();
        }
    }

    void render(Camera camera, RenderBuilding building, RenderBuilding ground, boolean cull) {
        submittedTriangles = 0;
        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glDepthFunc(GL20.GL_LEQUAL);
        Gdx.gl.glDisable(GL20.GL_CULL_FACE);
        Gdx.gl.glDisable(GL20.GL_BLEND);
        Gdx.gl.glDepthMask(true);
        var visible = !cull || camera.frustum.boundsInFrustum(building.bounds);
        color.bind();
        color.setUniformMatrix("u_camera", camera.combined);
        color.setUniformMatrix("u_sunCamera", sunCamera.combined);
        color.setUniformf("u_sun", TOWARD_SUN);
        color.setUniformf("u_eye", camera.position);
        color.setUniformf("u_shadowPixel", 1f / SHADOW_SIZE);
        color.setUniformf("u_paletteWidth", PALETTE_WIDTH);
        color.setUniformi("u_palette", 0);
        color.setUniformi("u_shadowmap", 1);
        color.setUniformi("u_image", 2);
        color.setUniformi("u_roomEnabled",roomLight==null?0:1);
        if (roomLight!=null) roomLight.bind(color);
        color.setUniformf("u_artScale",0f);
        color.setUniformi("u_glass", 0);
        color.setUniformi("u_ground", 1);
        shadowBuffer.getColorBufferTexture().bind(1);
        bind(ground);
        submittedTriangles += draw(color, ground.staticMesh, IDENTITY);
        if (!visible) return;
        color.setUniformf("u_artScale",artMaterialScale);
        color.setUniformi("u_ground", 0);
        bind(building);
        submittedTriangles += draw(color, building.staticMesh, IDENTITY);
        for (Motion item : building.moving) submittedTriangles += draw(color, item.mesh, item.part.transform());
    }

    void glass(RenderBuilding building) {
        if (building.translucent == null) return;
        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glEnable(GL20.GL_CULL_FACE);
        Gdx.gl.glCullFace(GL20.GL_BACK);
        Gdx.gl.glDepthMask(false);
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        color.bind();
        shadowBuffer.getColorBufferTexture().bind(1);
        bind(building);
        color.setUniformi("u_glass", 1);
        submittedTriangles += draw(color, building.translucent, IDENTITY);
        Gdx.gl.glDepthMask(true);
        Gdx.gl.glDisable(GL20.GL_BLEND);
        Gdx.gl.glDisable(GL20.GL_CULL_FACE);
    }

    private void bind(RenderBuilding building) {
        (building.image == null ? blankImage : building.image).bind(2);
        building.palette.texture.bind(0);
        color.setUniformi("u_layerCount", building.layerCount);
        if (building.layerCount > 0) {
            int size = building.layerCount * 4;
            color.setUniform4fv("u_zone[0]", building.zone, 0, size);
            color.setUniform4fv("u_basis[0]", building.basis, 0, size);
            color.setUniform4fv("u_ink[0]", building.ink, 0, size);
            color.setUniform1fv("u_repeat[0]", building.repeat, 0, building.layerCount);
        }
    }

    int submittedTriangles() { return submittedTriangles; }
    static long shadowBytesEstimate() { return (long) SHADOW_SIZE * SHADOW_SIZE * 8; }

    private static int draw(ShaderProgram program, Mesh mesh, Matrix4 transform) {
        if (mesh == null) return 0;
        program.setUniformMatrix("u_model", transform);
        mesh.render(program, GL20.GL_TRIANGLES);
        return mesh.getNumVertices() / 3;
    }

    @Override public void close() {
        color.dispose();
        shadow.dispose();
        shadowBuffer.dispose();
        blankImage.dispose();
    }
}
