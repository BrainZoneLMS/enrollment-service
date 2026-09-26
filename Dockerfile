# Stage 1: Build file JAR
FROM eclipse-temurin:21-jdk-alpine AS builder
WORKDIR /app

# Copy Maven wrapper & pom.xml
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw dependency:go-offline -B

# Copy mã nguồn & biên dịch
COPY src/ src/
RUN ./mvnw clean package -DskipTests

# Stage 2: Runtime Image gọn nhẹ
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

# Expose port nội bộ 8083
EXPOSE 8083

# Copy file jar từ Stage 1 sang
COPY --from=builder /app/target/*.jar app.jar

# Chạy ứng dụng trên Java 21
ENTRYPOINT ["java", "-jar", "app.jar"]
