package pz;

import java.nio.ByteBuffer;
import zombie.network.ClientChunkRequest;

public final class CacheCheck {
    public static void main(String[] args) throws InterruptedException {
        var request = new ClientChunkRequest();
        var chunk = new ClientChunkRequest.Chunk();
        var pool = ClientChunkRequest.freeBuffers;
        ByteBuffer large = ByteBuffer.allocate(BufferPool.LIMIT).limit(1);
        chunk.bb = large;
        request.releaseBuffer(chunk);
        assert chunk.bb == null;
        chunk.bb = ByteBuffer.allocate(16384);
        request.releaseBuffer(chunk);
        assert chunk.bb == null && pool.size() == 1;
        request.getByteBuffer(chunk);
        assert chunk.bb == large && chunk.bb.remaining() == BufferPool.LIMIT;
        request.releaseBuffer(chunk);
        pool.clear();
        Thread[] workers = new Thread[4];
        for (int i = 0; i < workers.length; i++) {
            workers[i] = Thread.startVirtualThread(() -> {
                for (int j = 0; j < 48; j++) pool.add(ByteBuffer.allocate(65536));
            });
        }
        for (Thread worker : workers) worker.join();
        assert pool.size() * 65536 == BufferPool.LIMIT;
        while (pool.poll() != null) { }
        assert pool.offer(large);
        assert !pool.offer(ByteBuffer.allocate(1));
        System.out.println("Chunk buffer accounting, reuse, clear and concurrent releases passed");
    }
}
