package pl.plener.bridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.regex.Pattern;

/**
 * Structure templates: a saved region of the site including block entity data (inventories, settings,
 * multiblock state), placed again anywhere and rotated. Stored as vanilla structure files in the world folder.
 */
final class Templates {
    private static final int MAX_SIZE = 64;
    private static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,64}");

    /**
     * Drops saved block entity data, so every block starts fresh and multiblocks form again around their new
     * position. Copied data keeps absolute controller positions and structure ids that point at the original.
     */
    private static final StructureProcessor FRESH = new StructureProcessor() {
        @Override
        public StructureTemplate.StructureBlockInfo processBlock(LevelReader level, BlockPos offset, BlockPos pos,
                StructureTemplate.StructureBlockInfo original, StructureTemplate.StructureBlockInfo current,
                StructurePlaceSettings settings) {
            return current.nbt() == null ? current : new StructureTemplate.StructureBlockInfo(current.pos(), current.state(), null);
        }

        @Override
        protected StructureProcessorType<?> getType() {
            // Only used to serialize processor lists; this one is never saved.
            return StructureProcessorType.NOP;
        }
    };

    private Templates() {}

    static JsonObject save(ServerLevel lvl, JsonObject a) {
        ResourceLocation id = id(a);
        BlockPos from = Api.pos(obj(a, "from")), to = Api.pos(obj(a, "to"));
        BlockPos min = new BlockPos(Math.min(from.getX(), to.getX()), Math.min(from.getY(), to.getY()), Math.min(from.getZ(), to.getZ()));
        Vec3i size = new Vec3i(Math.abs(from.getX() - to.getX()) + 1, Math.abs(from.getY() - to.getY()) + 1,
                Math.abs(from.getZ() - to.getZ()) + 1);
        if (size.getX() > MAX_SIZE || size.getY() > MAX_SIZE || size.getZ() > MAX_SIZE)
            throw new IllegalArgumentException("a template can be at most " + MAX_SIZE + " blocks along each axis");
        Api.loadedBox(lvl, from.getX(), from.getZ(), to.getX(), to.getZ());
        StructureTemplateManager manager = lvl.getStructureManager();
        StructureTemplate t = manager.getOrCreate(id);
        // Structure voids are skipped, so air inside the box is saved and clears whatever it is placed over.
        t.fillFromWorld(lvl, min, size, false, Blocks.STRUCTURE_VOID);
        if (!manager.save(id)) throw new IllegalStateException("could not write template " + id.getPath());
        return info(id, t);
    }

    /** Places the template with its minimum corner at x, y, z, rotated clockwise around that corner. */
    static JsonObject place(ServerLevel lvl, JsonObject a) {
        ResourceLocation id = id(a);
        StructureTemplate t = lvl.getStructureManager().get(id)
                .orElseThrow(() -> new IllegalArgumentException("no template " + id.getPath()));
        BlockPos pos = Api.pos(a);
        var settings = new StructurePlaceSettings().setRotation(rotation(a)).setIgnoreEntities(true);
        boolean fresh = !a.has("keepData") || !a.get("keepData").getAsBoolean();
        if (fresh) settings.addProcessor(FRESH);
        BoundingBox area = t.getBoundingBox(settings, pos);
        Api.loadedBox(lvl, area.minX(), area.minZ(), area.maxX(), area.maxZ());
        // Full block updates, so multiblock controllers notice their parts and form.
        if (!t.placeInWorld(lvl, pos, pos, settings, lvl.getRandom(), Block.UPDATE_ALL))
            throw new IllegalArgumentException("template " + id.getPath() + " is empty");
        BoundingBox box = t.getBoundingBox(settings, pos);
        if (fresh) {
            for (BlockPos p : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ()))
                Api.placedBy(lvl, p.immutable());
        }
        JsonObject o = info(id, t);
        o.add("from", Api.posJson(new BlockPos(box.minX(), box.minY(), box.minZ())));
        o.add("to", Api.posJson(new BlockPos(box.maxX(), box.maxY(), box.maxZ())));
        return o;
    }

    static JsonArray list(ServerLevel lvl) {
        StructureTemplateManager manager = lvl.getStructureManager();
        var arr = new JsonArray();
        manager.listTemplates()
                .filter(id -> id.getNamespace().equals(Plener.MODID))
                .sorted()
                .forEach(id -> manager.get(id).ifPresent(t -> arr.add(info(id, t))));
        return arr;
    }

    private static JsonObject info(ResourceLocation id, StructureTemplate t) {
        JsonObject o = new JsonObject();
        o.addProperty("name", id.getPath());
        Vec3i s = t.getSize();
        o.add("size", Api.posJson(new BlockPos(s.getX(), s.getY(), s.getZ())));
        return o;
    }

    private static ResourceLocation id(JsonObject a) {
        String name = a.has("name") ? a.get("name").getAsString() : "";
        if (!NAME.matcher(name).matches())
            throw new IllegalArgumentException("template name: 1-64 characters a-z, 0-9, _ or -");
        return ResourceLocation.tryParse(Plener.MODID + ":" + name);
    }

    private static Rotation rotation(JsonObject a) {
        int deg = a.has("rotation") ? a.get("rotation").getAsInt() : 0;
        return switch (deg) {
            case 0 -> Rotation.NONE;
            case 90 -> Rotation.CLOCKWISE_90;
            case 180 -> Rotation.CLOCKWISE_180;
            case 270 -> Rotation.COUNTERCLOCKWISE_90;
            default -> throw new IllegalArgumentException("rotation must be 0, 90, 180 or 270");
        };
    }

    private static JsonObject obj(JsonObject a, String key) {
        if (!a.has(key) || !a.get(key).isJsonObject()) throw new IllegalArgumentException("missing " + key);
        return a.getAsJsonObject(key);
    }
}
