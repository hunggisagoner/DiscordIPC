package hunggisagoner.discordipc.connection;

import com.google.gson.JsonParser;

import hunggisagoner.discordipc.Opcode;
import hunggisagoner.discordipc.Packet;

import java.io.EOFException;
import java.io.IOException;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

public class UnixConnection extends Connection {
    private static final int MAX_FRAME = 16 * 1024 * 1024;

    private final Selector s;
    private final SocketChannel sc;

    public UnixConnection(String name, Consumer<Packet> callback) throws IOException {
        super(callback);
        this.s = Selector.open();
        try {
            this.sc = SocketChannel.open(UnixDomainSocketAddress.of(name));
        } catch (IOException e) {
            s.close();
            throw e;
        }

        sc.configureBlocking(false);
        sc.register(s, SelectionKey.OP_READ);

        Thread thread = new Thread(this::run, "Discord IPC - Read thread");
        thread.setDaemon(true);
        thread.start();
    }

    private void run() {
        State state = State.Opcode;

        ByteBuffer intB = ByteBuffer.allocate(4);
        ByteBuffer dataB = null;
        Opcode opcode = null;

        try {
            while (!closed) {
                s.select();
                if (closed) break;

                switch (state) {
                    case Opcode -> {
                        if (read(intB)) break;
                        opcode = Opcode.valueOf(Integer.reverseBytes(intB.getInt(0)));
                        state = State.Length;
                        intB.rewind();
                    }
                    case Length -> {
                        if (read(intB)) break;
                        int length = Integer.reverseBytes(intB.getInt(0));
                        if (length < 0 || length > MAX_FRAME) throw new IOException("Bad frame length " + length);
                        dataB = ByteBuffer.allocate(length);
                        state = State.Data;
                        intB.rewind();
                    }
                    case Data -> {
                        if (read(dataB)) break;
                        String data = StandardCharsets.UTF_8.decode(dataB.rewind()).toString();
                        if (opcode != null) {
                            callback.accept(new Packet(opcode, JsonParser.parseString(data).getAsJsonObject()));
                        }
                        dataB = null;
                        state = State.Opcode;
                    }
                }
            }
        } catch (Exception e) {
            fireLost(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    /** Reads into the buffer; returns true while the buffer is still incomplete. */
    private boolean read(ByteBuffer buf) throws IOException {
        if (sc.read(buf) < 0) throw new EOFException("Discord closed the pipe");
        return buf.hasRemaining();
    }

    @Override
    protected void write(ByteBuffer buffer) {
        try {
            while (buffer.hasRemaining()) sc.write(buffer);
        } catch (IOException e) {
            fireLost(e.getMessage());
        }
    }

    @Override
    public void close() {
        closed = true;
        try {
            s.close();
            sc.close();
        } catch (IOException ignored) {}
    }

    private enum State {
        Opcode,
        Length,
        Data
    }
}
