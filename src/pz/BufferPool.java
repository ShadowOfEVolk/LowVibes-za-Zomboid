package pz;

import java.nio.ByteBuffer;
import java.util.concurrent.ConcurrentLinkedQueue;

// ClientChunkRequest uses add/poll; PlayerDownloadServer also clears the pool.
// Account capacity, not remaining bytes: the worker changes position and limit.
public final class BufferPool extends ConcurrentLinkedQueue<ByteBuffer> {
    static final int LIMIT = 8 * 1024 * 1024;
    private int bytes;

    @Override
    public boolean add(ByteBuffer buffer) {
        return offer(buffer);
    }

    @Override
    public synchronized boolean offer(ByteBuffer buffer) {
        if (buffer.capacity() > LIMIT - bytes) return false;
        super.offer(buffer);
        bytes += buffer.capacity();
        return true;
    }

    @Override
    public synchronized ByteBuffer poll() {
        ByteBuffer buffer = super.poll();
        if (buffer != null) bytes -= buffer.capacity();
        return buffer;
    }

    @Override
    public synchronized void clear() {
        super.clear();
        bytes = 0;
    }
}
