# compile
javac -d bin src/*.java

# java -cp src Main <ไฟล์งาน> <policy> <workers> <printer> <database>
java -cp bin Main workloads/jobs_standard.csv fcfs 3 1 2

java -cp bin Main workloads/jobs_standard.csv priority 3 1 2

java -cp bin Main workloads/jobs_standard.csv priority 1 1 2

java -cp bin Main workloads/jobs_standard.csv priority 5 1 2

java -cp bin Main workloads/jobs_printer.csv priority 3 1 2

java -cp bin Main workloads/jobs_printer.csv priority 3 2 2

java -cp bin Main workloads/jobs_standard.csv priority 3 1 2