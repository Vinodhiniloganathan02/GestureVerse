FROM eclipse-temurin:21-jdk-jammy

RUN apt-get update && apt-get install -y --no-install-recommends \
    libopencv-dev \
    libopencv-java \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app

COPY lib/ /app/lib/
COPY models/ /app/models/
COPY web/ /app/web/
COPY src/ /app/src/

RUN mkdir -p /app/bin && \
    find /app/src -name "*.java" ! -path "*/ui/*" ! -name "Main.java" > /tmp/sources.txt && \
    javac --release 21 -cp "/usr/share/java/opencv4/opencv-460.jar:/app/lib/*" -d /app/bin @/tmp/sources.txt

ENV PORT=8080
EXPOSE 8080

CMD ["sh", "-c", "java -Djava.library.path=/usr/lib/jni -cp '/app/bin:/usr/share/java/opencv4/*:/app/lib/*' web.GestureVerseWebServer"]
