
/**
 *เก็บสถิติและคำนวณผลการทำงานของระบบ หลังจาก Worker ทำ Job ต่าง ๆ
 *
 * ข้อกำหนดจากโจทย์ที่เกี่ยวกับคลาสนี้ (หัวข้อ 8):
 *   - Waiting Time, Turnaround Time, Throughput, Resource Wait Time
 *   - ต้องถูกอัปเดตจากหลาย Worker พร้อมกันได้อย่างปลอดภัย
 *   - ผลต้องสอดคล้องกับสมการตรวจสอบ:
 *       Turnaround = Waiting + workMs + Resource Wait + resourceMs
 *     ใช้สมการนี้ตรวจงานทีละชิ้นได้ว่าค่าไหนคำนวณผิด
 *
 * ข้อควรระวัง: ค่าเฉลี่ยของ Resource Wait ให้คิดเฉพาะงานที่ใช้ resource
 * ส่วนงานที่ resource = NONE ให้ถือว่า Resource Wait เป็น 0
 */
import java.util.List;

public class Statistics {

        // ตัวแปรสะสมเวลารวมมิลลิวินาที
        private long totalWaitingMs = 0L; // เวลารอทำงานรวมของ Job ทั้งหมด
        private long totalTurnaroundMs = 0L; // เวลาตั้งแต่ Job เข้าระบบจนทำงานเสร็จรวม
        private long totalResourceWaitMs = 0L; // เวลารอใช้ Resource รวมของ Job ที่ต้องใช้ Resource
        // long? เพราะเป็นตัวเลขจำนวนเต็มที่อาจมีค่ามาก และลงท้ายด้วย 0L เพื่อระบุว่าค่าเริ่มต้นเป็นชนิด long

        // ตัวแปรนับจำนวน Job
        private int completedJobs = 0; // จำนวน Job ที่ทำเสร็จแล้ว
        private int runningJobs = 0; // จำนวน Job ที่กำลังทำงานอยู่
        private int resourceJobs = 0; // นับเฉพาะ Job ที่ใช้ Resource เพื่อเอาไปเป็นตัวหาร avgResourceWait


        // นับงานที่เริ่มทำ
        public synchronized void jobStarted() {
                runningJobs++; // เมื่อ Worker เริ่มทำ Job จะเรียก Method นี้เพื่อเพิ่มจำนวนงานที่กำลังทำอยู่ทีละ 1
        }
        // ทำไมต้องใช้ synchronized?
        // เพราะ Worker หลายตัวอาจเรียก Method นี้พร้อมกัน หากไม่มีการควบคุม อาจเกิด Race Condition ทำให้จำนวนงานคลาดเคลื่อน
        // คำว่า synchronized ช่วยให้ Thread เข้าทำงานใน Method นี้ทีละตัวต่อ Object Statistics เดียวกัน


        // บันทึกคำนวณผลลัพธ์เมื่อ Job ทำเสร็จสมบูรณ์ 1 ชิ้น (ใช้ synchronized ป้องกัน Race Condition)
        public synchronized void recordCompletion(Job job) {
                // Waiting Time (WT) คือเวลาที่ Job รออยู่ก่อนเริ่มทำงานจริง
                // Waiting Time = เวลาเริ่มรันจริง - เวลาเข้าสู่ระบบจริง
                long waiting = job.startedAtMs - job.enteredAtMs;

                // Turnaround Time (TAT) คือเวลารวมตั้งแต่ Job เข้าระบบจนทำงานเสร็จสมบูรณ์
                // Turnaround Time = เวลาทำงานเสร็จสิ้น - เวลาเข้าสู่ระบบจริง
                long turnaround = job.completedAtMs - job.enteredAtMs;

                totalWaitingMs += waiting;
                totalTurnaroundMs += turnaround;

                // คิด Resource Wait Time เฉพาะ Job ที่ใช้ Resource เท่านั้น
                if (job.resource != ResourceType.NONE) {
                        totalResourceWaitMs += job.resourceWaitMs;
                        resourceJobs++; // เพิ่มตัวหารเฉพาะงานที่ใช้ Resource
                }
                completedJobs++; // เพิ่มจำนวนงานที่ทำเสร็จ
                runningJobs--; // ลดจำนวนงานที่กำลังรัน
        }

        // อ่านจำนวน Job ที่ทำเสร็จแล้ว 
        public synchronized int completedCount() {
                return completedJobs;
        }

        // อ่านจำนวน Job ที่กำลังรันอยู่บน Worker
        public synchronized int runningCount() {
                return runningJobs;
        }

        // คำนวณค่าเฉลี่ยและพิมพ์สรุปผลลัพธ์ใส่ตาราง
        public synchronized void printSummary(
                        List<Job> allJobs,
                        long makespanMs) {

                int totalJobs = allJobs.size(); //จำนวน Job ทั้งหมด

                // Average Waiting Time = เวลารอรวม ÷ จำนวน Job ทั้งหมด
                // Average Turnaround Time = Turnaround Time รวม ÷ จำนวน Job ทั้งหมด
                long avgWaiting = totalJobs == 0 ? 0 : totalWaitingMs / totalJobs;
                long avgTurnaround = totalJobs == 0 ? 0 : totalTurnaroundMs / totalJobs;

                // Average Resource Wait = เวลารอ Resource รวม ÷ จำนวน Job ที่ใช้ Resource
                long avgResourceWait = resourceJobs == 0 ? 0 : totalResourceWaitMs / resourceJobs;

                // Throughput = จำนวน Job ที่เสร็จ ÷ เวลารวมเป็นวินาที
                double throughput = makespanMs <= 0 ? 0.0 : completedJobs / (makespanMs / 1000.0);

                System.out.println();
                System.out.println("========== SUMMARY ==========");
                System.out.println(
                                "Jobs                 : "
                                                + completedJobs
                                                + "/"
                                                + totalJobs);

                System.out.println(
                                "Avg Waiting Time     : "
                                                + avgWaiting
                                                + " ms");

                System.out.println(
                                "Avg Turnaround Time  : "
                                                + avgTurnaround
                                                + " ms");

                System.out.printf(
                                "Throughput           : %.2f jobs/sec%n",
                                throughput);

                System.out.println(
                                "Avg Resource Wait    : "
                                                + avgResourceWait
                                                + " ms");

                System.out.println(
                                "Makespan             : "
                                                + makespanMs
                                                + " ms");

                System.out.println(
                                "=============================");
        }
}