package hunggisagoner.discordipc.connection;

import com.google.gson.JsonParser;

import hunggisagoner.discordipc.Opcode;
import hunggisagoner.discordipc.Packet;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

public class WinConnection extends Connection {
    private static final int MAX_FRAME = 16 * 1024 * 1024;

    private final RandomAccessFile raf;

    WinConnection(String name, Consumer<Packet> callback) throws IOException {
        super(callback);
        this.raf = new RandomAccessFile(name, "rw");

        Thread thread = new Thread(this::run, "Discord IPC - Read thread");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    protected void write(ByteBuffer buffer) {
        try {
            raf.write(buffer.array());
        } catch (IOException e) {
            fireLost(e.getMessage());
        }
    }

    private void run() {
        ByteBuffer intB = ByteBuffer.allocate(4);

        try {
            while (!closed) {
                readFully(intB);
                Opcode opcode = Opcode.valueOf(Integer.reverseBytes(intB.getInt(0)));

                readFully(intB);
                int length = Integer.reverseBytes(intB.getInt(0));
                if (length < 0 || length > MAX_FRAME) throw new IOException("Bad frame length " + length);

                ByteBuffer dataB = ByteBuffer.allocate(length);
                readFully(dataB);
                String data = StandardCharsets.UTF_8.decode(dataB.rewind()).toString();

                if (opcode != null) {
                    callback.accept(new Packet(opcode, JsonParser.parseString(data).getAsJsonObject()));
                }
            }
        } catch (Exception e) {
            fireLost(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private void readFully(ByteBuffer buffer) throws IOException {
        buffer.rewind();

        while (!closed && raf.length() < buffer.remaining()) {
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted");
            }
        }

        while (buffer.hasRemaining()) {
            if (raf.getChannel().read(buffer) < 0) throw new IOException("Discord closed the pipe");
        }
    }

    @Override
    public void close() {
        closed = true;
        try {
            raf.close();
        } catch (IOException ignored) {}
    }
}
