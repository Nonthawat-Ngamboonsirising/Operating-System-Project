import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

/** Multi-worker TCP file downloader. */
public class FileClient {
    private final String host, remoteName, mode;
    private final int port, workers;
    private final Path output;

    FileClient(String host, int port, String remoteName, Path output, int workers, String mode) {
        this.host = host; this.port = port; this.remoteName = remoteName;
        this.output = output; this.workers = workers; this.mode = mode;
    }

    private SocketChannel connect() throws IOException {
        SocketChannel ch = SocketChannel.open();
        ch.configureBlocking(true);
        ch.socket().connect(new InetSocketAddress(host, port), 10_000);
        ch.socket().setSoTimeout(30_000);
        return ch;
    }

    private long getSize() throws IOException {
        try (SocketChannel ch = connect()) {
            FileServer.writeLine(ch, "INFO " + remoteName);
            String response = FileServer.readLine(ch);
            if (response == null || response.startsWith("ERROR")) throw new IOException("INFO failed: " + response);
            if (!response.startsWith("SIZE ")) throw new IOException("Unexpected response: " + response);
            return Long.parseLong(response.substring(5).trim());
        }
    }

    private void download() throws Exception {
        long size = getSize();
        Path parent = output.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        if (Files.exists(output)) Files.delete(output);
        // Pre-size output so positional writes from different workers target the same final file.
        try (RandomAccessFile raf = new RandomAccessFile(output.toFile(), "rw")) { raf.setLength(size); }

        int actualWorkers = (int)Math.max(1, Math.min((long)workers, Math.max(1L, size)));
        ExecutorService pool = Executors.newFixedThreadPool(actualWorkers);
        List<Future<Long>> futures = new ArrayList<>();
        long base = size / actualWorkers;
        long startTime = System.nanoTime();
        try {
            for (int i = 0; i < actualWorkers; i++) {
                final long offset = i * base;
                final long length = (i == actualWorkers - 1) ? size - offset : base;
                futures.add(pool.submit(() -> downloadRange(offset, length)));
            }
            long received = 0;
            for (Future<Long> f : futures) received += f.get();
            if (received != size) throw new IOException("Byte count mismatch: expected " + size + ", received " + received);
        } finally {
            pool.shutdownNow();
        }
        double seconds = (System.nanoTime() - startTime) / 1_000_000_000.0;
        double mb = size / (1024.0 * 1024.0);
        System.out.printf(Locale.ROOT, "Download complete: %s%nSize: %d bytes (%.2f MiB)%nWorkers: %d | mode: %s%nTime: %.3f s%nThroughput: %.2f MiB/s%nSHA-256: %s%n",
                output, size, mb, actualWorkers, mode, seconds, seconds > 0 ? mb / seconds : 0, sha256(output));
    }

    private long downloadRange(long offset, long length) throws Exception {
        try (SocketChannel ch = connect()) {
            FileServer.writeLine(ch, "GET " + remoteName + " " + offset + " " + length);
            String response = FileServer.readLine(ch);
            if (response == null || response.startsWith("ERROR")) throw new IOException("GET failed: " + response);
            if (!response.startsWith("SIZE ")) throw new IOException("Unexpected response: " + response);
            long announced = Long.parseLong(response.substring(5).trim());
            if (announced != length) throw new IOException("Server announced " + announced + " bytes; expected " + length);

            long received = 0;
            if (mode.equals("nio")) {
                // NIO: SocketChannel อ่านข้อมูล และ FileChannel.write(buffer, position)
                // เขียนลงตำแหน่งที่กำหนด โดยไม่ใช้ shared file pointer
                try (FileChannel target = FileChannel.open(output, StandardOpenOption.WRITE)) {
                    ByteBuffer buffer = ByteBuffer.allocateDirect(64 * 1024);
                    while (received < length) {
                        buffer.clear();
                        buffer.limit((int)Math.min(buffer.capacity(), length - received));
                        int n = ch.read(buffer);
                        if (n < 0) throw new EOFException("Connection ended early");
                        if (n == 0) continue;
                        buffer.flip();
                        long position = offset + received;
                        while (buffer.hasRemaining()) position += target.write(buffer, position);
                        received += n;
                    }
                }
            } else {
                // แนวทางตามสไลด์: InputStream.read() รับข้อมูลเข้าบัฟเฟอร์ของโปรแกรม
                // แล้ว RandomAccessFile.seek() + write() บันทึกลงตำแหน่งของ worker นี้
                // worker แต่ละตัวเปิด RandomAccessFile ของตัวเอง จึงไม่แย่ง file pointer กัน
                try (InputStream in = ch.socket().getInputStream();
                     RandomAccessFile target = new RandomAccessFile(output.toFile(), "rw")) {
                    target.seek(offset);
                    byte[] bytes = new byte[8 * 1024];
                    while (received < length) {
                        int n = in.read(bytes, 0, (int)Math.min(bytes.length, length - received));
                        if (n < 0) throw new EOFException("Connection ended early");
                        target.write(bytes, 0, n);
                        received += n;
                    }
                }
            }
            return received;
        }
    }

    private static String sha256(Path path) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(path)) {
            byte[] buffer = new byte[64 * 1024]; int n;
            while ((n = in.read(buffer)) != -1) digest.update(buffer, 0, n);
        }
        StringBuilder out = new StringBuilder();
        for (byte b : digest.digest()) out.append(String.format("%02x", b));
        return out.toString();
    }

    private static void listFiles(String host, int port) throws IOException {
        try (SocketChannel ch = SocketChannel.open()) {
            ch.configureBlocking(true); ch.socket().connect(new InetSocketAddress(host, port), 10_000);
            FileServer.writeLine(ch, "LIST");
            while (true) {
                String line = FileServer.readLine(ch);
                if (line == null || line.equals("END")) break;
                System.out.println(line);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 3 || args.length > 6) {
            System.out.println("Usage: java FileClient <host> <port> <filename|LIST> [output-path] [workers] [traditional|nio]");
            System.out.println("Example: java FileClient 127.0.0.1 5050 sample.bin downloads/sample.bin 10 traditional");
            return;
        }
        String host = args[0]; int port = Integer.parseInt(args[1]); String name = args[2];
        if (name.equalsIgnoreCase("LIST")) { listFiles(host, port); return; }
        Path output = Paths.get(args.length >= 4 ? args[3] : name);
        int workers = args.length >= 5 ? Integer.parseInt(args[4]) : 10;
        String mode = args.length >= 6 ? args[5].toLowerCase() : "traditional";
        if (workers < 1) throw new IllegalArgumentException("workers must be >= 1");
        if (!mode.equals("traditional") && !mode.equals("nio")) throw new IllegalArgumentException("Mode must be traditional or nio");
        new FileClient(host, port, name, output, workers, mode).download();
    }
}
