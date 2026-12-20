# Fuseki 5.1.0 with the DEC reasoner.
#
# Build the jar first (mvn clean package -DskipTests), then:
#   docker build -t dec-reasoner .
#   docker run --rm -p 3030:3030 dec-reasoner
#
# The Shiro configuration copied below switches authentication off: use this image for local experiments only,
# never exposed on a network you do not control.
FROM stain/jena-fuseki:5.1.0

# The DEC jar goes on the classpath BEFORE fuseki-server.jar (see the CMD below): it contains a copy of Jena's
# org.apache.jena.reasoner.rulesys.impl.Generator that has to win over the one inside the Fuseki fat jar.
COPY target/dec-2.0.0.jar /jena-fuseki/

# The Fuseki assembler configuration of the project
COPY src/main/resources/config.ttl /jena-fuseki/config.ttl

# Create and set permissions for Fuseki directories
RUN mkdir -p /fuseki/databases && chmod 755 /fuseki/databases

# A Shiro configuration that disables authentication
COPY src/main/resources/shiro.ini /fuseki/shiro.ini

# Expose Fuseki port
EXPOSE 3030

# Start Fuseki with the configuration
CMD ["java", "-cp", "/jena-fuseki/dec-2.0.0.jar:/jena-fuseki/fuseki-server.jar", "org.apache.jena.fuseki.cmd.FusekiCmd", "--config=/jena-fuseki/config.ttl"]
