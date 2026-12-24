/**
 * สร้าง Exception สำหรับแจ้งข้อผิดพลาดเมื่อไฟล์ Workload CSV มีรูปแบบหรือข้อมูลไม่ถูกต้อง
 *
 * ข้อความของ exception นี้ออกแบบมาให้แสดงต่อผู้ใช้ได้โดยตรง
 * โดยระบุหมายเลขบรรทัดที่มีปัญหาเสมอ
 */

public class WorkloadFormatException extends Exception { // สร้าง Exception ของตัวเอง
    private static final long serialVersionUID = 1L;
    private final int lineNumber; // หมายเลขบรรทัดในไฟล์ เริ่มนับที่ 1 (หรือ 0 ถ้าปัญหาไม่ผูกกับบรรทัดใด)


    // เมื่อสร้าง Exception จะรับข้อมูล 2 อย่าง 1) lineNumber = บรรทัดที่พบปัญหา 2) reason = สาเหตุของปัญหา
    public WorkloadFormatException(int lineNumber, String reason) {
        super(lineNumber > 0
                ? "บรรทัดที่ " + lineNumber + ": " + reason // กรณีระบุบรรทัด
                : reason);                                  // กรณีปัญหาภาพรวม ไม่ระบุบรรทัด
        this.lineNumber = lineNumber;
    }
    // ทำไมใช้ super? เพราะต้องส่งข้อความแจ้งข้อผิดพลาดไปยังคลาส Exception เพื่อให้เรียกดูข้อความได้ด้วย getMessage()

    // ดึงหมายเลขบรรทัดที่มีปัญหา
    public int getLineNumber() {
        return lineNumber;
    }
} 