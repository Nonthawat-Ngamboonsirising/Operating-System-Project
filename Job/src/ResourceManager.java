/*
 * ควบคุมการเข้าถึง Resource ที่ใช้ร่วมกันระหว่าง Worker หลายตัว โดยใช้ Semaphore จัดการสิทธิ์การใช้งานทรัพยากร
 * ควบคุม PRINTER และ DATABASE ด้วย fair Semaphore (Thread-safe)
 * ข้อกำหนดจากโจทย์ที่เกี่ยวกับคลาสนี้:
 *   - หัวข้อ 5: ใช้ Semaphore ควบคุม PRINTER และ DATABASE
 *     จำนวน permit มาจาก command line (Config)
 *     ในส่วนบังคับให้สร้าง Semaphore แบบ fair = true
 *   - Worker ทุกตัวต้องใช้ ResourceManager object เดียวกัน
 *   - หัวข้อ 7: permit ต้องไม่สูญหายหรือค้าง แม้เกิด exception
 *     หรือถูก interrupt ระหว่างถือ resource
 *
 * คำถามที่จะถูกถามใน Demo:
 *   - ทำไมต้อง fair = true และถ้าเปลี่ยนเป็น false จะเกิดอะไรขึ้น
 *      ตอบ หมายถึงไม่บังคับใช้การจัดคิวแบบ Fair ทำให้ Worker ที่มาทีหลังอาจได้รับ Permit ก่อน Worker ที่รออยู่แล้วได้
 *   - ถ้า Thread ถูก interrupt หลัง acquire สำเร็จแต่ก่อน release โค้ดของกลุ่มยังคืน permit ได้หรือไม่
 *      ตอบ ได้ ถ้าโค้ดของ Worker ใช้ try-finally อย่างถูกต้อง
 *      หลักการคือ เมื่อ acquire() สำเร็จ Worker จะได้รับ Permit แล้ว
 *      หาก Thread ถูก Interrupt ระหว่างใช้งาน Resource การ Interrupt ไม่ได้คืน Permit ให้อัตโนมัติ ดังนั้นต้องมี finally เพื่อคืน Permit
 */
import java.util.concurrent.Semaphore;

public class ResourceManager {
    private final Semaphore printer;
    private final Semaphore database;
    private final int printerPermits;
    private final int databasePermits;

    public ResourceManager(int printerPermits, int databasePermits) {

        // ดักจับข้อมูล: จำนวน Permit ต้องมีอย่างน้อย 1 ขึ้นไป
        if (printerPermits < 1 || databasePermits < 1) {
            throw new IllegalArgumentException("จำนวน permit ต้องไม่น้อยกว่า 1");
        }
        // บันทึกจำนวน Permit
        this.printerPermits = printerPermits;
        this.databasePermits = databasePermits;

        // สร้าง Semaphore สำหรับ PRINTER และ DATABASE โดยกำหนด true เพื่อเปิดใช้งาน Fair Mode (ป้องกันการแซงคิว)
        // Fair Mode = เป็นการจัดลำดับการขอ Permit ของ Thread ที่รออยู่ โดย Semaphore จะให้ความสำคัญกับ Thread ที่รอก่อนตามลำดับคิว
        
        this.printer = new Semaphore(printerPermits, true);
        this.database = new Semaphore(databasePermits, true);
    }

     // ขอสิทธิ์ใช้ Resource (ถ้ากุญแจหมด Thread จะจอดรอคิวโดยไม่กิน CPU)
    public void acquire(ResourceType type) throws InterruptedException {

        switch (type) {

            case PRINTER:
                printer.acquire(); // ยื่นขอกุญแจ PRINTER
                break;

            case DATABASE:
                database.acquire(); // ยื่นขอกุญแจ DATABASE
                break;

            case NONE:
                break; // ถ้าไม่ต้องใช้ resource ให้ข้ามไป

            default: // แจ้งข้อผิดพลาดเมื่อพบประเภทที่ไม่รองรับ
                throw new IllegalArgumentException("Unknown resource type: " + type);
        }
    }

    // คืนสิทธิ์ Resource เข้าสู่ Semaphore (ต้องถูกเรียกใน try-finally ของ Worker เสมอ)
    public void release(ResourceType type) {

        switch (type) {

            case PRINTER:
                printer.release(); // คืนกุญแจ PRINTER
                break;

            case DATABASE:
                database.release(); // คืนกุญแจ DATABASE
                break;

            case NONE:
                break;

            default:
                throw new IllegalArgumentException("Unknown resource type: " + type);
        }
    }

    // ตรวจสอบสถานะ Resource
    public String status() {

        // จำนวน Permit ที่ใช้อยู่ = จำนวน Permit ทั้งหมด − จำนวน Permit ที่ว่างอยู่
        int printerUsed = printerPermits - printer.availablePermits();
        int databaseUsed = databasePermits - database.availablePermits();

        return String.format(
                "printer=%d/%d database=%d/%d", // ตัวอย่างผลลัพธ์: "printer=1/1 database=0/2"
                printerUsed,
                printerPermits,
                databaseUsed,
                databasePermits
        );
    }
}