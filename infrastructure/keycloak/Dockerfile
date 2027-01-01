FROM quay.io/keycloak/keycloak:26.1

COPY infrastructure/keycloak/energytwin-realm.template.json /opt/keycloak/init/energytwin-realm.template.json
COPY infrastructure/keycloak/RenderRealm.java /opt/keycloak/init/RenderRealm.java

ENTRYPOINT ["/bin/bash", "-c", "java /opt/keycloak/init/RenderRealm.java && exec /opt/keycloak/bin/kc.sh \"$@\"", "--"]
CMD ["start-dev", "--import-realm"]
