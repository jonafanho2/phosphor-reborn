package net.caffeinemc.phosphor.mixin.chunk.light;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.caffeinemc.phosphor.common.util.collections.DoubleBufferedLong2ObjectHashMap;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.DataLayerStorageMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(DataLayerStorageMap.class)
public abstract class MixinChunkToNibbleArrayMap {
    @Shadow
    private boolean cacheEnabled;

    @Shadow
    @Final
    private long[] lastSectionKeys;

    @Shadow
    @Final
    private DataLayer[] lastSections;

    @Shadow
    public abstract void clearCache();

    @Shadow
    @Final
    protected Long2ObjectOpenHashMap<DataLayer> map;

    @Unique
    private DoubleBufferedLong2ObjectHashMap<DataLayer> queue;
    @Unique
    private boolean isShared;
    // Indicates whether or not the extended data structures have been initialized
    @Unique
    private boolean init;

    @Unique
    protected boolean isShared() {
        return this.isShared;
    }

    @Unique
    protected boolean isInitialized() {
        return this.init;
    }

    /**
     * @reason Allow shared access, avoid copying
     * @author JellySquid
     */
    @Overwrite
    public void copyDataLayer(long sectionPos) {
        this.checkExclusiveOwner();

        this.queue.putSync(sectionPos, this.queue.getSync(sectionPos).copy());

        this.clearCache();
    }

    /**
     * @reason Allow shared access, avoid copying
     * @author JellySquid
     */
    @SuppressWarnings("OverwriteModifiers")
    @Overwrite
    public DataLayer getLayer(long sectionPos) {
        if (this.cacheEnabled) {
            // Hoist array field access out of the loop to allow the JVM to drop bounds checks
            long[] lastSectionKeys = this.lastSectionKeys;

            for (int i = 0; i < lastSectionKeys.length; ++i) {
                if (sectionPos == lastSectionKeys[i]) {
                    return this.lastSections[i];
                }
            }
        }

        // Move to a separate method to help the JVM inline methods
        return this.getUncached(sectionPos);
    }

    @Unique
    private DataLayer getUncached(long sectionPos) {
        DataLayer array;

        if (this.isShared) {
            array = this.queue.getAsync(sectionPos);
        } else {
            array = this.queue.getSync(sectionPos);
        }

        if (array == null) {
            return null;
        }

        if (this.cacheEnabled) {
            long[] lastSectionKeys = this.lastSectionKeys;
            DataLayer[] lastSections = this.lastSections;

            for (int i = lastSections.length - 1; i > 0; --i) {
                lastSectionKeys[i] = lastSectionKeys[i - 1];
                lastSections[i] = lastSections[i - 1];
            }

            lastSectionKeys[0] = sectionPos;
            lastSections[0] = array;
        }

        return array;
    }

    /**
     * @reason Allow shared access, avoid copying
     * @author JellySquid
     */
    @Overwrite
    public void setLayer(long sectionPos, DataLayer data) {
        this.checkExclusiveOwner();

        this.queue.putSync(sectionPos, data);
    }

    /**
     * @reason Allow shared access, avoid copying
     * @author JellySquid
     */
    @SuppressWarnings("OverwriteModifiers")
    @Overwrite
    public DataLayer removeLayer(long sectionPos) {
        this.checkExclusiveOwner();

        return this.queue.removeSync(sectionPos);
    }

    /**
     * @reason Allow shared access, avoid copying
     * @author JellySquid
     */
    @Overwrite
    public boolean hasLayer(long sectionPos) {
        if (this.isShared) {
            return this.queue.getAsync(sectionPos) != null;
        } else {
            return this.queue.containsSync(sectionPos);
        }
    }

    /**
     * Check if the light array table is exclusively owned (not shared). If not, an exception is thrown to catch the
     * invalid state. Synchronous writes can only occur while the table is exclusively owned by the writer/actor thread.
     */
    @Unique
    protected void checkExclusiveOwner() {
        if (this.isShared) {
            throw new IllegalStateException("Tried to synchronously write to light data array table after it was made shareable");
        }
    }

    /**
     * Returns the queue of pending changes for this map.
     */
    @Unique
    protected DoubleBufferedLong2ObjectHashMap<DataLayer> getUpdateQueue() {
        return this.queue;
    }

    /**
     * Makes this map a shared copy of another. The shared copy cannot be directly written into.
     */
    @Unique
    protected void makeSharedCopy(final DoubleBufferedLong2ObjectHashMap<DataLayer> queue) {
        this.queue = queue;
        this.isShared = true;

        this.queue.flushChangesSync();

        // Copies of this map should not re-initialize the data structures!
        this.init = true;
    }

    /**
     * Initializes the data for this extended chunk array map. This should only be called once with the initialization
     * of a subtype.
     * @throws IllegalStateException If the map has already been initialized
     */
    @Unique
    protected void init() {
        if (this.init) {
            throw new IllegalStateException("Map already initialized");
        }

        this.queue = new DoubleBufferedLong2ObjectHashMap<>();
        this.init = true;
    }
}
