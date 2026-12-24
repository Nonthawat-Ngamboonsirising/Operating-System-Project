import java.io.*; // นำเข้าแพ็กเกจสำหรับระบบ I/O ปกติ (InputStream, OutputStream, File ฯลฯ)
import java.net.*; // นำเข้าแพ็กเกจสำหรับระบบเครือข่าย (ServerSocket, Socket, InetSocketAddress)
import java.nio.channels.*; // นำเข้าแพ็กเกจ Channel ของ NIO สำหรับส่งข้อมูลประสิทธิภาพสูง (FileChannel, SocketChannel)
import java.nio.charset.StandardCharsets; // นำเข้าชุดตัวแปลงรหัสอักขระมาตรฐาน (UTF-8)
import java.nio.file.*; // นำเข้าแพ็กเกจจัดการระบบไฟล์ยุคใหม่ (Path, Files, StandardOpenOption)
import java.security.MessageDigest; // นำเข้าคลาสคำนวณ Hash (SHA-256) สำหรับยืนยันความถูกต้องของไฟล์
import java.util.*; // นำเข้าคลาส Utility พื้นฐาน (HexFormat, Objects)
import java.util.concurrent.*; // นำเข้าคลาสสำหรับ Multi-threading และ Thread Pool (Executors, ExecutorService)
import java.util.stream.Stream; // นำเข้าคลาส Stream API สำหรับการประมวลผลข้อมูลไฟล์ในโฟลเดอร์

/**
 * Multi-threaded File Download Server (TCP)
 *
 * วิธีรัน: java FileServer <port> <shareDir> [io|nio] [virtual|N]
 * io  = Traditional I/O
 * nio = NIO ใช้ FileChannel.transferTo() ส่งข้อมูลไปยัง SocketChannel
 *
 * Protocol:
 * LIST               -> รายชื่อไฟล์
 * INFO <file>        -> ขนาดไฟล์
 * HASH <file>        -> ค่า SHA-256
 * GET <file> <off> <len> -> ดาวน์โหลดข้อมูลตามช่วงที่กำหนด
 * QUIT               -> จบการเชื่อมต่อ
 */
public class FileServer {
    static final int BUF_SIZE = 64 * 1024; // กำหนดขนาดบัฟเฟอร์มาตรฐานไว้ที่ 64 KiB สำหรับ Traditional I/O
    static Path root;                      // ตัวแปรเก็บ Absolute Path ของโฟลเดอร์หลักที่อนุญาตให้แชร์ไฟล์
    static boolean nio;                    // ตัวแปรเก็บสถานะโหมดส่งข้อมูล (true = NIO transferTo, false = Traditional I/O)

    public static void main(String[] args) throws Exception {

        // ตรวจสอบว่าผู้ใช้ใส่ Argument มาอย่างน้อย 2 ตัวแปรหรือไม่ (พอร์ต และ โฟลเดอร์แชร์)
        if (args.length < 2) { // ถ้าน้อยกว่า 2 ตัวแปร
            System.err.println("Usage: java FileServer <port> <shareDir> [io|nio] [virtual|N]"); // แสดงข้อความแนะนำวิธีรัน
            return;
        }

        int port = Integer.parseInt(args[0]); // แปลงพอร์ตจาก Argument ตัวแรกเป็นตัวเลข integer
        root = Path.of(args[1]).toAbsolutePath().normalize(); // แปลงพาธโฟลเดอร์แชร์ให้เป็น Absolute Path และจัดรูปแบบพาธให้เป็นมาตรฐาน
        nio = args.length > 2 && args[2].equalsIgnoreCase("nio"); // เช็ก Argument ตัวที่ 3 ว่าระบุเป็น "nio" หรือไม่
        String threadOpt = args.length > 3 ? args[3] : "virtual"; // อ่านรูปแบบ Threading จาก Argument ตัวที่ 4 (ถ้าไม่ใส่ให้ใช้ "virtual")

        // เลือกสร้าง ExecutorService (Thread Pool) สำหรับจัดการ Connection ตามการตั้งค่าของผู้ใช้
        ExecutorService pool = threadOpt.equalsIgnoreCase("virtual") // เช็กว่าผู้ใช้ต้องการ Virtual Threads หรือไม่
                ? Executors.newVirtualThreadPerTaskExecutor()
                : Executors.newFixedThreadPool(Integer.parseInt(threadOpt)); // สร้าง Fixed Thread Pool ตามจำนวนตัวเลข Thread ที่ระบุ

        System.out.printf("Server start port=%d dir=%s mode=%s threads=%s%n",
                port, root, nio ? "NIO(transferTo)" : "Traditional I/O", threadOpt);

        if (nio) { // **************************************** กรณีเปิดใช้งานโหมด NIO

            // เปิดใช้งาน ServerSocketChannel ของ Java NIO สำหรับรอรับการเชื่อมต่อแบบ Channel
            try (ServerSocketChannel ssc = ServerSocketChannel.open()) { // สร้างและเปิด ServerSocketChannel
                ssc.bind(new InetSocketAddress(port)); // ผูก Channel เข้ากับพอร์ตที่กำหนดไว้

                while (true) { // ลูปทำงานตลอดเวลาเพื่อรอรับ Client รายใหม่
                    SocketChannel sc = ssc.accept(); // รอและตอบรับการเชื่อมต่อแบบ SocketChannel จาก Client

                    // ส่งงานประมวลผลการให้บริการ Client รายนี้เข้าไปใน Thread Pool
                    pool.submit(() -> { // ส่ง Task ให้ Thread ทำงานขนาน
                        try { // เริ่มต้นการให้บริการผ่านเมธอด serve
                            return serve(sc.socket().getInputStream(), // ดึง InputStream
                                    sc.socket().getOutputStream(), sc, sc); // ดึง OutputStream, Channel และตัวจัดการปิด Connection
                        } catch (IOException e) { // กรณีเกิด Exception ระหว่างให้บริการ Client
                            System.err.println("[conn] " + e); // พิมพ์ข้อความแจ้งเตือนข้อผิดพลาดออกทาง System.err
                            try { sc.close(); } catch (IOException ignore) { } // พยายามปิด SocketChannel เมื่อเกิดข้อผิดพลาด
                            return null; // คืนค่า null เพื่อจบ Task
                        }
                    });
                }
            }

        } else { // ******************************************** กรณีเปิดใช้งานโหมด Traditional I/O ปกติ

            // เปิดใช้งาน ServerSocket แบบคลาสสิกปกติสำหรับรอรับการเชื่อมต่อ
            try (ServerSocket ss = new ServerSocket(port)) { // สร้างและผูก ServerSocket เข้ากับพอร์ต

                while (true) { // ลูปทำงานตลอดเวลาเพื่อรอรับ Client รายใหม่
                    Socket s = ss.accept(); // รอและตอบรับการเชื่อมต่อแบบ Socket ปกติจาก Client

                    // ส่งงานประมวลผลการให้บริการ Client รายนี้เข้าไปใน Thread Pool
                    pool.submit(() -> { // ส่ง Task ให้ Thread ทำงานขนาน
                        try { // เริ่มต้นการให้บริการผ่านเมธอด serve
                            return serve(s.getInputStream(), // ดึง InputStream จาก Socket
                                    s.getOutputStream(), null, s); // ดึง OutputStream, ป้อน Channel เป็น null, และส่ง Socket ตัวรับผิดชอบ
                        } catch (IOException e) { // กรณีเกิด Exception ระหว่างให้บริการ Client
                            System.err.println("[conn] " + e); // พิมพ์ข้อความแจ้งเตือนข้อผิดพลาด
                            try { s.close(); } catch (IOException ignore) { } // พยายามปิด Socket เมื่อเกิดข้อผิดพลาด
                            return null; // คืนค่า null เพื่อจบ Task
                        }
                    });
                }
            }
        }
    }

    // เมธอดประมวลผลรับคำสั่งจาก Client ในแต่ละการเชื่อมต่อ และกระจายงานไปยังเมธอดคำสั่งที่เกี่ยวข้อง
    static Void serve(InputStream in, OutputStream out, // รับ InputStream และ OutputStream สำหรับสื่อสาร
                      SocketChannel ch, Closeable conn) { // รับ SocketChannel (ถ้ามี) และวัตถุ Closeable สำหรับปิด Connection
        try (conn) { // ใช้ try-with-resources เพื่อปิด Connection อัตโนมัติเมื่อทำงานเสร็จ
            String line;
            
            // วนลูปอ่านคำสั่งทีละบรรทัดจาก Client ตราบใดที่ยังส่งข้อมูลมาและไม่ปิดการเชื่อมต่อ
            while ((line = readLine(in)) != null) { // อ่านบรรทัดคำสั่ง
                String[] p = line.trim().split("\\s+"); // ตัดช่องว่างหัวท้ายและแยกข้อความคำสั่งด้วย Space

                // แยกการทำงานตามประเภทของคำสั่งด้วย switch-case (แปลงเป็นตัวพิมพ์ใหญ่)
                switch (p[0].toUpperCase()) { // ตรวจสอบคำสั่งหลัก
                    case "LIST" -> list(out); // ถ้าคำสั่งคือ LIST ให้เรียกเมธอด list ส่งรายชื่อไฟล์
                    case "INFO" -> info(p, out); // ถ้าคำสั่งคือ INFO ให้เรียกเมธอด info แจ้งขนาดไฟล์
                    case "HASH" -> hash(p, out); // ถ้าคำสั่งคือ HASH ให้เรียกเมธอด hash คำนวณและส่งค่า SHA-256
                    case "GET"  -> get(p, in, out, ch); // ถ้าคำสั่งคือ GET ให้เรียกเมธอด get จัดส่งเนื้อหาไฟล์
                    case "QUIT" -> { // ถ้าคำสั่งคือ QUIT
                        send(out, "BYE\n"); // ส่งข้อความตอบกลับ "BYE\n" ให้ Client
                        return null; // จบการทำงานเมธอด serve เพื่อปิดการเชื่อมต่อ
                    }
                    default -> send(out, "ERROR 400 Unknown command\n"); // กรณีส่งคำสั่งที่ไม่รู้จัก ให้ตอบกลับ ERROR 400
                }
            }
        } catch (IOException e) { // ดักจับ Exception เกี่ยวกับ I/O ทางการเชื่อมต่อ
            System.err.println("[conn] " + e); // พิมพ์ข้อความแจ้งเตือนข้อผิดพลาด
        }
        return null; // คืนค่า null เพื่อสิ้นสุดการทำงาน
    }

    // ************************************************* จัดการคำสั่งจาก Client 

    // เมธอดสำหรับคำสั่ง LIST: อ่านและส่งรายชื่อไฟล์ทั้งหมดที่อยู่ในโฟลเดอร์แชร์กลับไปให้ Client
    static void list(OutputStream out) throws IOException { // ส่งรายชื่อไฟล์
        StringBuilder sb = new StringBuilder(); // ตัวแปรสำหรับสร้างข้อความสรุปรายชื่อไฟล์ทั้งหมด

        try (Stream<Path> s = Files.list(root)) { // อ่านรายการไฟล์ในโฟลเดอร์ root แบบ Stream และปิดอัตโนมัติเมื่อเสร็จ
            for (Path f : (Iterable<Path>) s.filter(Files::isRegularFile).sorted()::iterator) { // กรองเอาเฉพาะไฟล์ปกติและเรียงลำดับชื่อ
                String name = f.getFileName().toString(); // ดึงชื่อไฟล์ออกมาเป็น String

                // ข้ามชื่อไฟล์ที่มีช่องว่าง เนื่องจากโครงสร้างคำสั่งใช้ Space เป็นตัวแบ่งข้อมูล (Delimiter)
                if (name.contains(" ")) continue; // ถ้ามีช่องว่างให้ข้ามไฟล์นี้ไป

                sb.append("FILE ").append(name).append(' ') // ต่อข้อความรูปแบบ "FILE <ชื่อไฟล์> "
                        .append(Files.size(f)).append('\n'); // ต่อขนาดไฟล์และขึ้นบรรทัดใหม่
            }
        }

        sb.append("END\n"); // เติมข้อความ "END\n" เพื่อแจ้ง Client ว่าการส่งรายชื่อไฟล์เสร็จสิ้นแล้ว
        send(out, sb.toString()); // ส่งข้อความสรุปทั้งหมดผ่าน OutputStream
    }

    // เมธอดสำหรับคำสั่ง INFO: ตรวจสอบและส่งขนาดของไฟล์ที่ Client ร้องขอกลับไป
    static void info(String[] p, OutputStream out) throws IOException { // ตรวจสอบและส่งขนาดไฟล์
        if (p.length != 2) { // ตรวจสอบว่าพารามิเตอร์คำสั่งระบุมาครบ 2 ส่วนหรือไม่ (INFO <filename>)
            send(out, "ERROR 400 Usage: INFO <filename>\n"); // แจ้งเตือนรูปแบบคำสั่งไม่ถูกต้อง
            return;
        }

        Path f = resolve(p[1]); // แปลงชื่อไฟล์และตรวจสอบความปลอดภัยให้อยู่ในโฟลเดอร์ที่แชร์
        if (f == null) { // ถ้าหาไฟล์ไม่พบหรือพยายามเข้าถึงไฟล์นอกเขตโฟลเดอร์
            send(out, "ERROR 404 File not found\n"); // แจ้งเตือนไม่พบไฟล์
            return; // จบการทำงานเมธอด
        } // จบการเช็กการมีอยู่ของไฟล์

        send(out, "SIZE " + Files.size(f) + "\n"); // ส่งขนาดของไฟล์กลับไปในรูปแบบ "SIZE <bytes>\n"
    }

    // เมธอดสำหรับคำสั่ง HASH: คำนวณค่า SHA-256 ของไฟล์และส่งกลับไปให้ Client
    static void hash(String[] p, OutputStream out) throws IOException { // คำนวณและส่งค่า Hash
        if (p.length != 2) { // ตรวจสอบรูปแบบคำสั่งว่าระบุพารามิเตอร์ครบหรือไม่ (HASH <filename>)
            send(out, "ERROR 400 Usage: HASH <filename>\n"); // แจ้งเตือนรูปแบบคำสั่งไม่ถูกต้อง
            return; // จบการทำงานเมธอด
        } // จบการเช็กพารามิเตอร์

        Path f = resolve(p[1]); // แปลงชื่อไฟล์และตรวจสอบความปลอดภัยในระดับระบบไฟล์
        if (f == null) { // ถ้าไฟล์ไม่มีอยู่จริงหรือพาธไม่ปลอดภัย
            send(out, "ERROR 404 File not found\n"); // แจ้งเตือนไม่พบไฟล์
            return; // จบการทำงานเมธอด
        } // จบการเช็กไฟล์

        send(out, "HASH " + sha256(f) + "\n"); // คำนวณ Hash และส่งตอบกลับในรูปแบบ "HASH <sha256_hex>\n"
    } // จบเมธอด hash

    // เมธอดสำหรับคำสั่ง GET: ตรวจสอบเงื่อนไขการขอขอบเขตข้อมูลไฟล์ ก่อนเริ่มส่งไบต์ข้อมูลจริง
    static void get(String[] p, InputStream in, // พารามิเตอร์ข้อความคำสั่ง และ Stream ขาเข้า
                    OutputStream out, SocketChannel ch) throws IOException { // Stream ขาออก และ Channel สำหรับ NIO

        // ตรวจสอบว่าคำสั่งส่งพารามิเตอร์มาครบ 4 ส่วนหรือไม่ (GET <filename> <offset> <length>)
        if (p.length != 4) { // ถ้าน้อยกว่าหรือมากกว่า 4 ส่วน
            send(out, "ERROR 400 Usage: GET <filename> <offset> <length>\n"); // แจ้งเตือนข้อผิดพลาดรูปแบบคำสั่ง
            return; // จบการทำงานเมธอด
        } // จบการเช็กพารามิเตอร์

        long off, len; // ตัวแปรเก็บจุดเริ่มต้น (offset) และความยาวข้อมูล (length)

        // ลองแปลงข้อความ Offset และ Length ให้เป็นตัวเลข long
        try { // แปลงตัวเลข
            off = Long.parseLong(p[2]); // แปลง Offset
            len = Long.parseLong(p[3]); // แปลง Length
        } catch (NumberFormatException e) { // ถ้าระบุค่าที่ไม่ใช่ตัวเลข
            send(out, "ERROR 400 offset/length must be numbers\n"); // แจ้งเตือนตัวเลขไม่ถูกต้อง
            return; // จบการทำงานเมธอด
        } // จบการแปลงตัวเลข

        Path f = resolve(p[1]); // ตรวจสอบพาธและชื่อไฟล์
        if (f == null) { // ถ้าไม่เจอไฟล์
            send(out, "ERROR 404 File not found\n"); // แจ้งตอบกลับ ERROR 404
            return; // จบการทำงานเมธอด
        } // จบการเช็กไฟล์

        long size = Files.size(f); // อ่านขนาดจริงทั้งหมดของไฟล์

        // ป้องกันการขอข้อมูลนอกขอบเขตของไฟล์ (Range Validation)
        if (off < 0 || len < 0 || off > size || len > size - off) { // ถ้า Offset/Length ติดลบ หรือเกินขนาดไฟล์จริง
            send(out, "ERROR 416 Invalid range (file size=" + size + ")\n"); // ตอบกลับข้อผิดพลาด Range เกินขอบเขต
            return; // จบการทำงานเมธอด
        } // จบการเช็กขอบเขตข้อมูล

        // ส่ง Header ตอบกลับ "OK <length>\n" แจ้ง Client ถึงจำนวนไบต์ที่จะเริ่มทยอยส่งให้
        send(out, "OK " + len + "\n"); // ส่งตอบกลับสถานะ OK

        // เลือกวิธีการส่งเนื้อหาไฟล์ตามโหมด nio ที่ถูกตั้งค่าไว้ตอนเริ่มต้นเซิร์ฟเวอร์
        if (nio) { // ถ้าเปิดโหมด NIO
            sendNio(f, off, len, ch); // สั่งส่งข้อมูลด้วย Zero-Copy NIO (transferTo)
        } else { // ถ้าไม่ใช่โหมด NIO
            sendTraditional(f, off, len, out); // สั่งส่งข้อมูลด้วย Traditional I/O (Buffer read/write)
        } // จบเงื่อนไขเช็กโหมดส่งข้อมูล
    } // จบเมธอด get

    // ********************************** วิธีส่งข้อมูล 2 รูปแบบ ***********************************************************

    // วิธีส่งข้อมูลแบบ Traditional I/O: อ่านไบต์จากไฟล์เข้า RAM Buffer แล้วเขียนออกทาง OutputStream
    static void sendTraditional(Path f, long off, long len, // พาธไฟล์, จุดเริ่มต้น, ความยาวที่ส่ง
                                OutputStream out) throws IOException { // Stream ทางออก
        try (RandomAccessFile raf = new RandomAccessFile(f.toFile(), "r")) { // เปิดไฟล์เพื่ออ่านอย่างเดียวด้วย RandomAccessFile

            raf.seek(off); // เลื่อนตำแหน่ง Pointer การอ่านไฟล์ไปยัง Offset ที่ Client ร้องขอ
            byte[] buf = new byte[BUF_SIZE]; // สร้างอาร์เรย์บัฟเฟอร์ขนาด 64 KiB สำหรับรับส่งข้อมูล
            long remaining = len; // ตัวแปรนับจำนวนไบต์ที่ยังคงต้องอ่านส่งอีก

            // วนลูปอ่านข้อมูลจากดิสก์และส่งออกทาง Socket จนกว่าจะครบตามจำนวนที่ขอ
            while (remaining > 0) { // วนลูปอ่านข้อมูลจนกว่า remaining จะหมด
                int n = raf.read(buf, 0, (int) Math.min(buf.length, remaining)); // อ่านข้อมูลลงบัฟเฟอร์ตามขนาดไบต์ที่เหลือ

                if (n < 0) throw new EOFException("file shrank while sending"); // ถ้าอ่านได้ติดลบ แสดงว่าขนาดไฟล์ถูกหดลดลงระหว่างส่ง

                out.write(buf, 0, n); // เขียนไบต์จากบัฟเฟอร์จำนวน n ไบต์ ออกไปยัง OutputStream
                remaining -= n; // หักลบจำนวนไบต์ที่ส่งสำเร็จออกจาก remaining
            } // จบการลูปส่งข้อมูลแบบ Traditional I/O

            out.flush(); // ดันไบต์ข้อมูลที่อาจค้างอยู่ในระบบออกไปทางเครือข่ายทันที
        } // ปิด RandomAccessFile อัตโนมัติเมื่อออกจาก try
    } // จบเมธอด sendTraditional

    // วิธีส่งข้อมูลแบบ NIO: ใช้ transferTo เพื่อส่งไบต์ตรงจากดิสก์ไป SocketChannel (Zero-Copy)
    static void sendNio(Path f, long off, long len, // พาธไฟล์, จุดเริ่มต้น, ความยาวที่ส่ง
                        SocketChannel ch) throws IOException { // SocketChannel ปลายทาง
        try (FileChannel fc = FileChannel.open(f, // เปิด FileChannel สำหรับอ่านไฟล์
                java.nio.file.StandardOpenOption.READ)) { // โหมด READ

            long pos = off, remaining = len; // ตัวแปรเก็บตำแหน่งเขียนไฟล์ปัจจุบัน และจำนวนไบต์ที่เหลือ
            int zeros = 0; // ตัวนับจำนวนครั้งที่ transferTo คืนค่าเป็น 0 ไบต์ (เพื่อป้องกัน Infinite Loop เมื่อ Network Buffer เต็ม)

            // วนลูปโอนย้ายไบต์ข้อมูลจาก FileChannel ไปยัง SocketChannel จนครบ
            while (remaining > 0) { // วนลูปโอนย้ายข้อมูล
                long n = fc.transferTo(pos, remaining, ch); // โอนย้ายข้อมูลโดยตรงจาก Kernel File ไปยัง Kernel Socket

                if (n == 0) { // กรณีส่งข้อมูลได้ 0 ไบต์ในรอบนั้น
                    if (pos >= fc.size()) // ถ้าตำแหน่งอ่านไฟล์เกินขนาดไฟล์จริง
                        throw new EOFException("file shrank while sending"); // แจ้งไฟล์หดระหว่างส่ง

                    if (++zeros > 100000) // ถ้าลองส่งแล้วได้ 0 ไบต์ติดต่อกันเกิน 100,000 ครั้ง
                        throw new IOException("transferTo stuck (buffer full)"); // แจ้งบัฟเฟอร์เครือข่ายติดขัด/เต็ม

                    Thread.yield(); // สลับการทำงานให้ Thread อื่นได้ใช้ CPU บ้างเพื่อรอช่องสัญญาณว่าง **ตรงนี้ทำให้เสียเวลามาก และทำให้ช้ากว่า IO
                    continue; // ข้ามไปรอบถัดไป
                }

                zeros = 0; // รีเซ็ตตัวนับเมื่อสามารถส่งข้อมูลได้ตามปกติ
                pos += n; // ขยับตำแหน่งอ่านไฟล์ขึ้นตามจำนวนไบต์ที่ส่งได้สำเร็จ
                remaining -= n; // หักลบจำนวนไบต์ที่ส่งสำเร็จออกจาก remaining
            }
        }
    }

    // ---------------- เมธอดช่วยเหลือ ----------------

    // เมธอดสำหรับตรวจสอบชื่อไฟล์และจำกัดขอบเขตการเข้าถึงไฟล์ ไม่ให้เข้าถึงนอกโฟลเดอร์แชร์ (Path Traversal Protection)
    static Path resolve(String name) { // ตรวจสอบและ resolve พาธไฟล์
        if (name.isEmpty() || name.contains("/") || name.contains("\\") // ป้องกันชื่อไฟล์ว่าง หรือมีสัญลักษณ์แบ่งพาธ directory
                || name.equals("..") || name.equals(".")) { // ป้องกันการใช้ Path Relative ย้อนกลับไปยังโฟลเดอร์ชั้นนอก
            return null; // คืนค่า null หากพบความเสี่ยงด้านความปลอดภัย
        } // จบการเช็กอักขระอันตราย

        Path f = root.resolve(name).normalize(); // นำชื่อไฟล์ไปต่อท้ายโฟลเดอร์ root แล้วจัดรูปแบบพาธให้เป็นมาตรฐาน

        return (f.getParent() != null // ตรวจสอบว่ามี Parent Folder อยู่จริง
                && f.getParent().equals(root) // ตรวจสอบว่า Parent Folder ต้องเป็นโฟลเดอร์ root แชร์หลักเท่านั้น
                && Files.isRegularFile(f)) ? f : null; // ตรวจสอบว่าเป็นไฟล์ปกติ และคืนค่า Path หรือ null
    } // จบเมธอด resolve

    // เมธอดช่วยแปลงข้อความ String เป็นไบต์ UTF-8 แล้วส่งออกทาง OutputStream ทันที
    static void send(OutputStream out, String s) throws IOException { // เมธอดช่วยส่งข้อความ
        out.write(s.getBytes(StandardCharsets.UTF_8)); // แปลง String เป็น UTF-8 bytes แล้วเขียนลง Stream
        out.flush(); // ดันไบต์ออกทันที
    } // จบเมธอด send

    // เมธอดสำหรับอ่านข้อความคำสั่งจาก InputStream ทีละไบต์จนเจอตัวขึ้นบรรทัดใหม่ ('\n')
    static String readLine(InputStream in) throws IOException { // เมธอดอ่านคำสั่ง 1 บรรทัด
        ByteArrayOutputStream bo = new ByteArrayOutputStream(); // สร้างตัวสะสมไบต์ใน RAM
        int b; // ตัวแปรเก็บค่าไบต์ที่อ่านได้

        while ((b = in.read()) != -1) { // วนลูปอ่านไบต์ทีละอักขระจนกว่าจะหมด Stream (-1)
            if (b == '\n') { // ถ้าเจอตัวอักษรขึ้นบรรทัดใหม่ ('\n')
                return bo.toString(StandardCharsets.UTF_8).replace("\r", ""); // แปลงไบต์สะสมเป็น String UTF-8 และตัด '\r' ออก
            } // จบการเช็ก \n

            // ป้องกันการโจมตีหรือการส่งคำสั่งที่ยาวผิดปกติเกินขนาดบัฟเฟอร์ 8 KiB
            if (bo.size() > 8192) throw new IOException("line too long"); // ถ้าคำสั่งยาวเกิน 8KB ให้ throw Exception

            bo.write(b); // สะสมไบต์ที่อ่านได้ลงใน ByteArrayOutputStream
        } // จบการลูปอ่านทีละไบต์

        return bo.size() == 0 ? null : bo.toString(StandardCharsets.UTF_8); // คืนค่า null หากไม่มีข้อมูล หรือคืนค่า String UTF-8
    } // จบเมธอด readLine

    // เมธอดสำหรับคำนวณค่า SHA-256 Hash ของไฟล์เพื่อส่งให้ Client ใช้เช็กความถูกต้อง
    static String sha256(Path f) throws IOException { // เมธอดคำนวณ SHA-256
        try (InputStream is = Files.newInputStream(f)) { // เปิด InputStream อ่านไฟล์
            MessageDigest md = MessageDigest.getInstance("SHA-256"); // สร้างตัวสร้างค่า Hash อัลกอริทึม SHA-256
            byte[] buf = new byte[1 << 20]; // สร้างบัฟเฟอร์ขนาด 1 MiB (1024x1024 bytes)
            int n; // ตัวแปรเก็บจำนวนไบต์ที่อ่านได้

            // วนลูปอ่านข้อมูลไฟล์ทีละส่วนเพื่ออัปเดตเข้าตัวคำนวณ Hash
            while ((n = is.read(buf)) > 0) { // อ่านจนหมดไฟล์
                md.update(buf, 0, n); // ป้อนข้อมูลไบต์เข้า MessageDigest
            } // จบการลูปอ่านไฟล์คำนวณ Hash

            return HexFormat.of().formatHex(md.digest()); // แปลงไบต์ Hash ผลลัพธ์ให้เป็น Hex String เลขฐาน 16
        } catch (java.security.NoSuchAlgorithmException e) { // ถ้าระบบไม่รองรับ SHA-256
            throw new IOException(e); // ห่อ Exception แล้ว throw ออกไป
        } // จบ catch
    } // จบเมธอด sha256
} // จบ คลาสหลัก FileServer