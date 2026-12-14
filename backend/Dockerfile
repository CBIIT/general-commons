# Build stage
FROM maven:3.9.16-eclipse-temurin-25-noble AS build
WORKDIR /usr/src/app
# download dependencies
COPY pom.xml .
RUN mvn -B dependency:go-offline dependency:resolve-plugins -DskipTests
# copy source code and build the project
COPY src ./src
RUN mvn -B package -DskipTests

# Production stage
FROM tomcat:11.0.30-jre25-temurin-noble AS fnl_base_image
# set environment variables
ENV JAVA_OPTS="-XX:InitialRAMPercentage=25 -XX:MaxRAMPercentage=70"
ENV TZ="America/New_York"
EXPOSE 8080
# remove existing webapps (including examples), copy the new war file, and run as non-root
RUN useradd -r nonrootuser && rm -rf /usr/local/tomcat/webapps/*
# copy the war file
COPY --from=build /usr/src/app/target/CDS-*.war /usr/local/tomcat/webapps/ROOT.war
# change ownership of the tomcat directory to the nonroot user
RUN chown -R nonrootuser:nonrootuser /usr/local/tomcat
RUN apt-get update \
    && apt-get install -y --only-upgrade \
        bsdutils \
        libblkid1 \
        libexpat1=2.6.1-2ubuntu0.9 \
        libmount1 \
        libsmartcols1 \
        libssl3t64 \
        libuuid1 \
        libzstd1=1.5.5+dfsg2-2ubuntu0.1 \
        mount \
        openssl \
        tar=1.35+dfsg-3ubuntu0.5 \
        util-linux \
    && rm -rf /var/lib/apt/lists/*
# switch to nonroot user
USER nonrootuser
