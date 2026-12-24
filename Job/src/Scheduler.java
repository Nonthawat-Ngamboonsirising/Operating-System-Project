/**
 * รับ Job จาก JobGenerator แล้วส่งเข้า ReadyQueue เพื่อรอให้ Worker นำไปทำงาน
 *
 * ข้อกำหนดจากโจทย์ (หัวข้อ 2 และ 4):
 *   - Scheduler เป็น Thread บังคับ ห้ามให้ JobGenerator ใส่งานลง Ready Queue โดยตรง
 *   - รับผิดชอบการจัดลำดับตามนโยบาย FCFS หรือ Priority
 *
 * ข้อควรคิด:
 *   - Scheduler รับงานจาก JobGenerator ผ่านอะไร และรอโดยไม่กิน CPU อย่างไร --> รับผ่าน BlockingQueue และรอด้วย take()
 * ตอบ Scheduler รับงานผ่าน BlockingQueue<Job> ที่เก็บไว้ในตัวแปร inputQueue
 * และใช้ Method take() เพื่อรอรับงาน เมื่อคิวว่าง Thread จะพักรอจนกว่าจะมีงานเข้ามา จึงไม่ต้องวนตรวจสอบคิวตลอดเวลาและไม่เกิด Busy Waiting

 *   - เมื่อ JobGenerator ปล่อยงานครบแล้ว Scheduler รู้ได้อย่างไรว่าควรหยุด --> ได้รับ POISON_PILL → ปิด ReadyQueue → จบ Thread
ตอบ  JobGenerator ส่ง Object พิเศษที่เรียกว่า POISON_PILL เข้ามาใน inputQueue เมื่อ Scheduler รับ Object นี้ได้ 
จะตรวจสอบด้วย job == POISON_PILL จากนั้นเรียก readyQueue.close() เพื่อแจ้ง Worker และใช้ return เพื่อจบการทำงานของ Scheduler
 */
import java.util.concurrent.BlockingQueue;
public class Scheduler extends Thread {
    // POISON_PILL คือ Job พิเศษที่สร้างขึ้นเพื่อใช้ส่งสัญญาณว่า JobGenerator สร้างและส่งงานครบแล้ว
    public static final Job POISON_PILL =
            new Job(
                    "__SCHEDULER_STOP__",
                    0,
                    Integer.MAX_VALUE,
                    0,
                    ResourceType.NONE,
                    0,
                    Integer.MAX_VALUE
            );

    private final BlockingQueue<Job> inputQueue; // คิวรับงานมาจาก JobGenerator (arrivalQueue)
    private final ReadyQueue readyQueue;           // คิวพร้อมรันสำหรับ Worker
    private final ProjectLogger logger;            // ตัวบันทึก Log

    public Scheduler( // Constructor รับ Object 3 ตัวจากส่วนอื่นของโปรแกรม
            BlockingQueue<Job> inputQueue, // 1. คิวรับงาน
            ReadyQueue readyQueue, // 2. คิวพร้อมทำงาน
            ProjectLogger logger) { // 3. ตัวบันทึก log

        super("scheduler"); // ตั้งชื่อ Thread ว่า "scheduler"
        this.inputQueue = inputQueue;
        this.readyQueue = readyQueue;
        this.logger = logger;
    }

    @Override
    public void run() {

        try {
            // 1: วนรับงาน
            while (true) {
                // Scheduler เรียก inputQueue.take() เพื่อรับ Job จากคิว ถ้าคิวว่าง Scheduler จะนอนรอโดยไม่กิน CPU
                Job job = inputQueue.take();
                // take()? เพราะ BlockingQueue.take() จะรอจนกว่าจะมี Job เข้ามา หากคิวว่าง Thread จะพักรอโดยไม่วนตรวจสอบซ้ำ ๆ แบบ Busy Waiting


                // 2:ตรวจสอบ POISON_PILL
                // หาก Job ที่ได้รับเป็น POISON_PILL แสดงว่า JobGenerator แจ้งว่าส่งงานครบแล้ว
                if (job == POISON_PILL) {
                    readyQueue.close(); // เรียก readyQueue.close() เพื่อปิดคิวพร้อมทำงานและปลุก Worker ที่กำลังรอ
                    return; // ใช้ return เพื่อจบการทำงานของ run()
                }


                // 3: ส่ง Job เข้า ReadyQueue
                // หาก Job ที่ได้รับไม่ใช่ POISON_PILL Scheduler จะส่งงานเข้า ReadyQueue แล้วบันทึก Log ว่า Job นั้นอยู่ในสถานะ READY
                readyQueue.add(job);
                logger.systemEvent(
                        job.id + " READY"
                );
            }

        } catch (InterruptedException e) {
            // ส่วนนี้ใช้จัดการเมื่อ Scheduler ถูก Interrupt ระหว่างรอรับงาน
            Thread.currentThread().interrupt(); // 1. คืนสถานะ Interrupt ตั้งค่าสถานะ Interrupt กลับไว้ เพื่อให้โค้ดส่วนอื่นสามารถตรวจสอบได้ว่า Thread นี้เคยถูกขัดจังหวะ
            readyQueue.close(); // 2. ปิด ReadyQueue เพื่อแจ้งให้ Worker ที่กำลังรอรับงานตื่นขึ้นมาและตรวจสอบว่าคิวถูกปิดแล้ว
        }
    }
}