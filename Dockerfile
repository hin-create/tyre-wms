FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -q dependency:copy-dependencies -DoutputDirectory=lib
COPY src ./src
RUN javac -encoding UTF-8 -cp "lib/*" -d classes src/*.java
COPY web ./web
RUN mkdir -p web/lib && \
    curl -fsSL https://cdn.jsdelivr.net/npm/jsqr@1.4.0/dist/jsQR.js -o web/lib/jsQR.js && \
    curl -fsSL https://cdn.jsdelivr.net/npm/qrcode-generator@1.4.4/qrcode.js -o web/lib/qrcode.js && \
    curl -fsSL https://cdn.jsdelivr.net/npm/jsbarcode@3.11.6/dist/JsBarcode.all.min.js -o web/lib/JsBarcode.all.min.js

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/classes ./classes
COPY --from=build /app/lib ./lib
COPY --from=build /app/web ./web
RUN mkdir -p data
ENV PORT=8080
EXPOSE 8080
CMD ["java", "-Dfile.encoding=UTF-8", "-cp", "classes:lib/*", "Main"]
