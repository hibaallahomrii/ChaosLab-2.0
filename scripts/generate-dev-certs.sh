#!/usr/bin/env bash
set -euo pipefail

# Generation de certificats TLS auto-signes (developpement uniquement)
mkdir -p certs
PASSWORD="${1:-changeit-dev-only}"

keytool -genkeypair \
  -alias chaoslab-node \
  -keyalg RSA -keysize 2048 \
  -storetype PKCS12 \
  -keystore certs/chaoslab-keystore.p12 \
  -storepass "$PASSWORD" \
  -keypass "$PASSWORD" \
  -validity 365 \
  -dname "CN=ChaosLab Coordinator, OU=DistributedLab, O=ChaosLab, L=Local, C=TN" \
  -ext "SAN=dns:localhost,dns:coordinator,dns:node-1,dns:node-2,dns:node-3,dns:node-4,dns:node-5,ip:127.0.0.1"

keytool -exportcert \
  -alias chaoslab-node \
  -storetype PKCS12 \
  -keystore certs/chaoslab-keystore.p12 \
  -storepass "$PASSWORD" \
  -file certs/chaoslab-cert.cer

keytool -importcert \
  -noprompt \
  -alias chaoslab-node \
  -storetype PKCS12 \
  -keystore certs/chaoslab-truststore.p12 \
  -storepass "$PASSWORD" \
  -file certs/chaoslab-cert.cer

echo "Certificats PKCS12 generes dans ./certs"
