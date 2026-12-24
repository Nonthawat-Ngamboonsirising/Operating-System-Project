### 1. คำสั่ง LIST (ดูรายชื่อไฟล์ทั้งหมดในโฟลเดอร์ share) เปิด Terminal ใหม่
# java -cp classes FileClient <host> <port> list
java -cp classes FileClient localhost 8080 list

### 2. คำสั่ง INFO (ดูขนาดไฟล์)
# java -cp classes FileClient <host> <port> info <file>
java -cp classes FileClient localhost 8080 info test.bin
java -cp classes FileClient localhost 8080 info VDO.mov

### 3. คำสั่ง DOWNLOAD (ซึ่งเบื้องหลังจะยิงคำสั่ง INFO, HASH และ GET ตามช่วง Offset ให้เอง)
# java -cp classes FileClient <host> <port> download <file> [io|nio] [workers=10] [repeat=1] [outDir=downloads]
java -cp classes FileClient localhost 8080 download test.bin io 10 1 downloads










# เชื่อมต่อไปยัง Server พอร์ต 8080
nc localhost 8080

# จากนั้นลองพิมพ์คำสั่งพวกนี้แล้วกด Enter:
LIST
INFO test.bin
HASH test.bin
GET test.bin 0 1024
QUIT