package pz;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import zombie.VirtualZombieManager;
import zombie.characters.IsoPlayer;
import zombie.characters.IsoZombie;
import zombie.core.skinnedmodel.advancedanimation.AdvancedAnimator;
import zombie.core.skinnedmodel.advancedanimation.AnimLayer;
import zombie.core.skinnedmodel.advancedanimation.SubLayerSlot;
import zombie.iso.CellLoader;
import zombie.iso.IsoChunkMap;
import zombie.iso.IsoGridSquare;
import zombie.iso.ObjectCache;
import zombie.network.ClientChunkRequest;
import zombie.network.GameServer;
import zombie.network.ServerMap;
import zombie.network.packets.RequestDataPacket;
import zombie.popman.NetworkZombieList;
import zombie.popman.NetworkZombieManager;
import zombie.popman.NetworkZombiePacker;
import zombie.popman.NetworkZombieSimulator;
import zombie.util.CappedConcurrentQueue;
import zombie.util.Pool;

public final class ServerCaches {
    private static final VarHandle REUSABLE, MEMBERS, ROOT_LAYER, SUB_LAYERS;
    private static final VarHandle OWNERS, CONNECTION_LIST, EXTRA_UPDATES;
    private static final long IDLE_NS = 30_000_000_000L;
    private static long lastBusy;
    private static boolean armed;

    static {
        try {
            var lookup = MethodHandles.privateLookupIn(VirtualZombieManager.class, MethodHandles.lookup());
            REUSABLE = lookup.findVarHandle(VirtualZombieManager.class, "reusableZombies", ArrayDeque.class);
            MEMBERS = lookup.findVarHandle(VirtualZombieManager.class, "reusableZombieSet", HashSet.class);
            var animator = MethodHandles.privateLookupIn(AdvancedAnimator.class, MethodHandles.lookup());
            ROOT_LAYER = animator.findVarHandle(AdvancedAnimator.class, "rootLayer", AnimLayer.class);
            SUB_LAYERS = animator.findVarHandle(AdvancedAnimator.class, "subLayers", List.class);
            OWNERS = MethodHandles.privateLookupIn(NetworkZombieManager.class, MethodHandles.lookup())
                    .findVarHandle(NetworkZombieManager.class, "owns", NetworkZombieList.class);
            CONNECTION_LIST = MethodHandles.privateLookupIn(NetworkZombieList.class, MethodHandles.lookup())
                    .findVarHandle(NetworkZombieList.class, "networkZombies", LinkedList.class);
            EXTRA_UPDATES = MethodHandles.privateLookupIn(NetworkZombiePacker.class, MethodHandles.lookup())
                    .findVarHandle(NetworkZombiePacker.class, "extraUpdate", HashSet.class);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    // Server thread only, between packet dispatches. A logging-in connection
    // counts as busy even before its player or first cell exists.
    public static void tick(ServerMap map) {
        long now = System.nanoTime();
        if (!GameServer.udpEngine.connections.isEmpty() || !GameServer.Players.isEmpty()
                || !map.loadedCells.isEmpty() || map.zombieMap.size() != 0) {
            lastBusy = now;
            armed = true;
            trimZombies(512);
            return;
        }
        if (!armed || now - lastBusy < IDLE_NS) return;

        boolean more = drain(CellLoader.isoObjectCache, 4096);
        more |= drain(CellLoader.isoTreeCache, 256);
        if (more) return;
        armed = false;

        // RequestDataManager copies multipart payloads. No in-flight buffers,
        // loader-owned deques or pending world saves are removed here.
        RequestDataPacket.largeFileBbReader = null;
        RequestDataPacket.largeFileBbWriter = null;
        RequestDataPacket.largeFileBb = null;
        ClientChunkRequest.freeBuffers.clear();
        drain(IsoChunkMap.chunkStore, 64);
        drain(IsoGridSquare.isoGridSquareCache, 1024);

        // clearTargetAuth resets the owner on the zombie but leaves the old
        // connection's list alive. Only discard these lists in an empty world.
        clearConnections((NetworkZombieList) OWNERS.get(NetworkZombieManager.getInstance()));
        NetworkZombiePacker packer = NetworkZombiePacker.getInstance();
        clearConnections(packer.zombiesRequest);
        packer.zombiesToSend.clear();
        ((HashSet<?>) EXTRA_UPDATES.get(packer)).clear();
        NetworkZombieSimulator.getInstance().reset();
        trimZombies(64);
        System.out.println("[compact] idle caches trimmed; reusable zombies="
                + VirtualZombieManager.instance.reusableZombiesSize());
    }

    // ServerLOS no longer tracks this player. Like IsoPlayer.Reset, drop
    // both generations of sight history, not the world objects themselves.
    public static void forgetSight(IsoPlayer player) {
        player.getSpottedList().clear();
        player.getLastSpotted().clear();
    }

    private static void clearConnections(NetworkZombieList list) {
        synchronized (list.lock) {
            ((LinkedList<?>) CONNECTION_LIST.get(list)).clear();
        }
    }

    private static void trimZombies(int keep) {
        VirtualZombieManager manager = VirtualZombieManager.instance;
        if (manager.reusableZombiesSize() <= keep) return;
        var queue = (ArrayDeque<?>) REUSABLE.get(manager);
        var members = (HashSet<?>) MEMBERS.get(manager);
        // Only fully reset zombies; never touch recentlyRemoved or reusedThisFrame.
        while (queue.size() > keep) {
            IsoZombie zombie = (IsoZombie) queue.removeFirst();
            members.remove(zombie);
            // resetForReuse keeps the animator alive for the next spawn. Once
            // evicted, its layers would root the whole zombie in PoolStacks.inUse.
            AdvancedAnimator animator = zombie.getAdvancedAnimator();
            var slots = (List<?>) SUB_LAYERS.get(animator);
            while (!slots.isEmpty()) ((SubLayerSlot) slots.removeLast()).release();
            ROOT_LAYER.set(animator, Pool.tryRelease(animator.getRootLayer()));
        }
    }

    private static void drain(CappedConcurrentQueue<?> queue, int keep) {
        while (queue.size() > keep && queue.poll() != null) { }
    }

    private static boolean drain(ObjectCache<?> cache, int keep) {
        // pop() maintains the game's per-thread lists and atomic size. Bound
        // per-tick work, and stop if only other threads' private lists remain.
        for (int i = 0; i < 4096; i++) {
            if (cache.size() <= keep || cache.pop() == null) return false;
        }
        return cache.size() > keep;
    }
}
