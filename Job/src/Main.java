import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * เป็นจุดเริ่มต้นและตัวควบคุมการทำงานของโปรแกรมทั้งหมดครับ
 * วิธีรัน: java Main jobs_standard.csv priority 3 1 2
 */
public class Main {
        public static void main(String[] args) {
                Config config;

                // 1. อ่านและตรวจสอบ Arguments จาก Command Line
                try {
                        config = Config.parse(args); // นำ Argument ที่ได้รับตอนรันโปรแกรมไปให้ Config ตรวจสอบก่อน หากข้อมูลไม่ถูกต้อง จะเข้าสู่ catch เพื่อแสดงข้อความผิดพลาดและวิธีใช้งาน
                } catch (IllegalArgumentException e) {
                        System.err.println("ผิดพลาด: " + e.getMessage()); // แสดงข้อความ error
                        System.err.println();
                        System.err.println(Config.USAGE); // แสดงวิธีใช้งาน
                        System.exit(1); // จบโปรแกรมทันทีถ้า argument ไม่ถูกต้อง
                        return;
                }

                ProjectLogger logger = new ProjectLogger();
                List<Job> jobs;

                // 2. โหลดไฟล์ Workload CSV
                try {
                        logger.systemStart(config); // บันทึก Log เริ่มระบบ
                        jobs = WorkloadLoader.load(config.workloadPath); // อ่านข้อมูล Job จากไฟล์ CSV และนำมาเก็บใน jobs
                } catch (WorkloadFormatException e) { // ข้อมูลในไฟล์มีรูปแบบไม่ถูกต้อง
                        System.err.println("ไฟล์ workload ผิดรูปแบบ — " + e.getMessage()); // ฟอร์แมต CSV ผิด
                        System.exit(1);
                        return;
                } catch (java.io.IOException e) { // เกิดปัญหาในการเปิดหรืออ่านไฟล์
                        System.err.println("เปิดไฟล์ \"" + config.workloadPath + "\" ไม่ได้"); // หาไฟล์ไม่เจอ
                        System.err.println("ตรวจว่าไฟล์มีอยู่จริงและ path ถูกต้อง");
                        System.exit(1);
                        return;
                }

                logger.systemEvent("โหลดงานได้ " + jobs.size() + " ชิ้น"); // แจ้งจำนวน Job ที่โหลดได้

                // 3. สร้างส่วนประกอบสำหรับใช้ร่วมกันทั้งระบบ
                ResourceManager resources = new ResourceManager(config.printerPermits, config.databasePermits); // ตัวคุมSemaphore จัดการสิทธิ์ใช้ Printer และ Database
                ReadyQueue readyQueue = new ReadyQueue(config.policy); // คิวพร้อมรันตามPolicy FCFS/Priority
                Statistics statistics = new Statistics(); // ตัวเก็บสถิติมุมมองรวม
                BlockingQueue<Job> schedulerInput = new LinkedBlockingQueue<>(); // คิวเชื่อมระหว่าง Generator -> Scheduler

                // 4. สร้าง Threads ทั้งหมด
                Scheduler scheduler = new Scheduler(schedulerInput, readyQueue, logger); // Thread จัดคิว
                JobGenerator generator = new JobGenerator(jobs, schedulerInput, logger); // Thread ปล่อยงาน
                Monitor monitor = new Monitor(readyQueue, resources, statistics, logger); // Thread พิมพ์สถานะ
                List<Worker> workers = new ArrayList<>();
                for (int i = 1; i <= config.workers; i++) {
                        workers.add(new Worker("worker-" + i, readyQueue, resources, statistics, logger)); // สร้างWorkerตามจำนวนที่ตั้งไว้
                }

                // 5. เริ่มทำงาน Threads ทุกตัว
                scheduler.start(); // .start() ใช้เริ่มการทำงานของ Thread โดย JVM จะจัดการให้ Thread เหล่านี้ทำงานตามกลไกของระบบ
                for (Worker worker : workers) {
                        worker.start();
                }
                monitor.start();
                generator.start();

                // 6. รอให้ Thread ทั้งหมดทำงานเสร็จอย่างปลอดภัย (Graceful Shutdown)
                try {
                        generator.join(); // รอ Generator ปล่อยงานหมด
                        scheduler.join(); // รอ Scheduler จัดงานเข้าคิวจนเจอ Poison Pill

                        for (Worker worker : workers) {
                                worker.join(); // รอ Worker ทุกตัวทำงานจนคิวว่างและปิดตัวลง
                        }

                        monitor.shutdown(); // สั่งปิด Monitor
                        monitor.join(); // รอ Monitor จบการทำงาน

                } catch (InterruptedException e) {
                        // กรณี Main ถูกสั่ง Interrupt ให้สั่ง Interrupt กระจายไปยังทุก Thread
                        Thread.currentThread().interrupt();

                        generator.interrupt();
                        scheduler.interrupt();
                        for (Worker worker : workers) {
                                worker.interrupt();
                        }
                        monitor.shutdown();

                        try {
                                generator.join();
                                scheduler.join();
                                for (Worker worker : workers) {
                                        worker.join();
                                }
                                monitor.join();
                        } catch (InterruptedException ignored) {
                                Thread.currentThread().interrupt();
                        }
                        return;
                }

                // 7. คำนวณค่า Makespan จากเวลา completedAtMs ของ Job ชิ้นสุดท้าย
                long makespanMs = 0L;
                for (Job job : jobs) {
                        if (job.completedAtMs > makespanMs) {
                                makespanMs = job.completedAtMs;
                        }
                }

                // 8. พิมพ์สรุปผลลัพธ์สถิติ (Summary)
                statistics.printSummary(jobs, makespanMs);

                // 9. บันทึก Log ปิดระบบ (SYSTEM_STOP)
                logger.systemStop(statistics.completedCount(), jobs.size());
        }
}
