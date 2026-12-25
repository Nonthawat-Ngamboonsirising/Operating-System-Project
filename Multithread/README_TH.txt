  RandomAccessFile.seek(offset) -> read(byte[]) -> OutputStream.write(byte[])
  ฝั่ง client: InputStream.read(byte[]) -> RandomAccessFile.seek(offset) -> write(byte[])
- ใช้บัฟเฟอร์ 8 KiB เพื่อให้เห็นรูปแบบ read/write แบบดั้งเดิม
- NIO mode ยังคงใช้ FileChannel.transferTo() ที่ server และ FileChannel positional write ที่ client

วิธี Compile
  javac FileServer.java FileClient.java

เตรียมโฟลเดอร์ไฟล์บน Server เช่น server_files/sample.bin

Traditional server:
  java FileServer server_files 5050 traditional
NIO server:
  java FileServer server_files 5050 nio

ดูไฟล์ที่มี:
  java FileClient 127.0.0.1 5050 LIST

ดาวน์โหลด 1 worker:
  java FileClient 127.0.0.1 5050 sample.bin downloads/traditional-1.bin 1 traditional

ดาวน์โหลด 10 workers:
  java FileClient 127.0.0.1 5050 sample.bin downloads/traditional-10.bin 10 traditional

NIO 1 worker:
  java FileClient 127.0.0.1 5050 sample.bin downloads/nio-1.bin 1 nio

NIO 10 workers:
  java FileClient 127.0.0.1 5050 sample.bin downloads/nio-10.bin 10 nio

ต้อง restart server เพื่อเปลี่ยน mode ระหว่าง traditional กับ nio
ทำแต่ละกรณีอย่างน้อย 3 รอบ และจดเวลา/throughput จาก output

เปรียบเทียบ hash กับไฟล์ต้นฉบับบนเครื่อง server:
  sha256sum server_files/sample.bin downloads/traditional-10.bin

หมายเหตุ: Client แสดง SHA-256 ของไฟล์ที่ดาวน์โหลด แต่ต้องนำไปเทียบกับ hash ต้นฉบับเอง
