import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.concurrent.*;

/**
 * Multi-threaded file server.
 * Protocol (one UTF-8 line per header, followed by raw bytes for GET):
 *   LIST                 -> FILE <name> <size> ... then END
 *   INFO <name>          -> SIZE <size>
 *   GET <name> <off> <len> -> SIZE <len>, then exactly len bytes
 *   ERROR <code> <message>
 */
public class FileServer {
    private final Path root;
    private final int port;
    private final String mode;
    private final ExecutorService pool = Executors.newFixedThreadPool(
            Math.max(4, Runtime.getRuntime().availableProcessors() * 2));

    public FileServer(Path root, int port, String mode) throws IOException {
        this.root = root.toRealPath();
        this.port = port;
        this.mode = mode;
    }

    public void start() throws IOException {
        try (ServerSocketChannel server = ServerSocketChannel.open()) {
            server.bind(new InetSocketAddress(port));
            System.out.println("FileServer listening on port " + port + " | mode=" + mode + " | root=" + root);
            while (true) {
                SocketChannel client = server.accept();
                pool.submit(() -> handle(client));
            }
        }
    }

    private void handle(SocketChannel ch) {
        try (SocketChannel client = ch) {
            client.configureBlocking(true);
            String request = readLine(client);
            if (request == null) return;
            String[] p = request.trim().split("\\s+");
            if (p.length == 0) { writeLine(client, "ERROR BAD_REQUEST Empty request"); return; }
            switch (p[0].toUpperCase()) {
                case "LIST": handleList(client); break;
                case "INFO":
                    if (p.length != 2) { writeLine(client, "ERROR BAD_REQUEST Usage: INFO filename"); break; }
                    Path info = safeFile(p[1]);
                    if (info == null) { writeLine(client, "ERROR NOT_FOUND File not found"); break; }
                    writeLine(client, "SIZE " + Files.size(info));
                    break;
                case "GET":
                    if (p.length != 4) { writeLine(client, "ERROR BAD_REQUEST Usage: GET filename offset length"); break; }
                    long offset, length;
                    try { offset = Long.parseLong(p[2]); length = Long.parseLong(p[3]); }
                    catch (NumberFormatException e) { writeLine(client, "ERROR BAD_RANGE Invalid offset/length"); break; }
                    handleGet(client, p[1], offset, length);
                    break;
                default: writeLine(client, "ERROR BAD_COMMAND Unknown command");
            }
        } catch (Exception e) {
            System.err.println("Client handler error: " + e.getMessage());
        }
    }

    private void handleList(SocketChannel ch) throws IOException {
        try (DirectoryStream<Path> files = Files.newDirectoryStream(root)) {
            for (Path f : files) {
                if (Files.isRegularFile(f)) writeLine(ch, "FILE " + f.getFileName() + " " + Files.size(f));
            }
            writeLine(ch, "END");
        }
    }

    private void handleGet(SocketChannel client, String name, long offset, long length) throws IOException {
        Path file = safeFile(name);
        if (file == null) { writeLine(client, "ERROR NOT_FOUND File not found"); return; }
        long size = Files.size(file);
        if (offset < 0 || length < 0 || offset > size || length > size - offset) {
            writeLine(client, "ERROR BAD_RANGE Requested range is outside file"); return;
        }
        writeLine(client, "SIZE " + length);
        if (length == 0) return;

        if (mode.equals("nio")) {
            try (FileChannel source = FileChannel.open(file, StandardOpenOption.READ)) {
                long pos = offset, remaining = length;
                while (remaining > 0) {
                    long sent = source.transferTo(pos, remaining, client);
                    if (sent <= 0) throw new EOFException("transferTo made no progress");
                    pos += sent;
                    remaining -= sent;
                }
            }
        } else {
            // แนวทางตามสไลด์: อ่านไฟล์ด้วย RandomAccessFile แล้ว seek ไปยัง offset
            // จากนั้น read() เข้า byte[] ของโปรแกรม และ write() ออกทาง socket
            try (RandomAccessFile fileInput = new RandomAccessFile(file.toFile(), "r")) {
                fileInput.seek(offset);
                OutputStream out = client.socket().getOutputStream();
                byte[] buffer = new byte[8 * 1024];
                long remaining = length;
                while (remaining > 0) {
                    int n = fileInput.read(buffer, 0, (int)Math.min(buffer.length, remaining));
                    if (n < 0) throw new EOFException("Unexpected end of file");
                    out.write(buffer, 0, n);
                    remaining -= n;
                }
                out.flush();
            }
        }
    }

    private Path safeFile(String name) throws IOException {
        // Only allow a simple file name; prevents ../ path traversal.
        if (name.contains("/") || name.contains("\\") || name.equals(".") || name.equals("..")) return null;
        Path candidate = root.resolve(name).normalize();
        if (!candidate.startsWith(root) || !Files.isRegularFile(candidate)) return null;
        return candidate;
    }

    static String readLine(SocketChannel ch) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ByteBuffer one = ByteBuffer.allocate(1);
        while (true) {
            one.clear(); int n = ch.read(one);
            if (n < 0) return bytes.size() == 0 ? null : bytes.toString(StandardCharsets.UTF_8.name());
            if (n == 0) continue;
            byte b = one.array()[0];
            if (b == '\n') return bytes.toString(StandardCharsets.UTF_8.name()).replace("\r", "");
            bytes.write(b);
        }
    }
    static void writeLine(SocketChannel ch, String s) throws IOException {
        ByteBuffer b = StandardCharsets.UTF_8.encode(s + "\n");
        while (b.hasRemaining()) ch.write(b);
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 1 || args.length > 3) {
            System.out.println("Usage: java FileServer <shared-folder> [port] [traditional|nio]"); return;
        }
        Path root = Paths.get(args[0]);
        int port = args.length >= 2 ? Integer.parseInt(args[1]) : 5050;
        String mode = args.length >= 3 ? args[2].toLowerCase() : "traditional";
        if (!mode.equals("traditional") && !mode.equals("nio")) throw new IllegalArgumentException("Mode must be traditional or nio");
        if (!Files.isDirectory(root)) throw new IllegalArgumentException("Folder does not exist: " + root);
        new FileServer(root, port, mode).start();
    }
}
