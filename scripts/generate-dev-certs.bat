@echo off
setlocal enabledelayedexpansion

REM ============================================================================
REM Generation de certificats TLS auto-signes (developpement local uniquement)
REM Ne JAMAIS utiliser ces mots de passe de demonstration en production.
REM ============================================================================

if not exist certs mkdir certs

set PASSWORD=%1
if "%PASSWORD%"=="" set PASSWORD=changeit-dev-only

echo [ChaosLab Security] Generation du KeyStore PKCS12 dans certs\chaoslab-keystore.p12 ...
keytool -genkeypair ^
  -alias chaoslab-node ^
  -keyalg RSA -keysize 2048 ^
  -storetype PKCS12 ^
  -keystore certs\chaoslab-keystore.p12 ^
  -storepass %PASSWORD% ^
  -keypass %PASSWORD% ^
  -validity 365 ^
  -dname "CN=ChaosLab Coordinator, OU=DistributedLab, O=ChaosLab, L=Local, C=TN" ^
  -ext "SAN=dns:localhost,dns:coordinator,dns:node-1,dns:node-2,dns:node-3,dns:node-4,dns:node-5,ip:127.0.0.1"

if errorlevel 1 (
  echo [ERREUR] Echec de keytool. Verifiez que le JDK 17 est dans le PATH.
  exit /b 1
)

echo [ChaosLab Security] Export du certificat public dans certs\chaoslab-cert.cer ...
keytool -exportcert ^
  -alias chaoslab-node ^
  -storetype PKCS12 ^
  -keystore certs\chaoslab-keystore.p12 ^
  -storepass %PASSWORD% ^
  -file certs\chaoslab-cert.cer

echo [ChaosLab Security] Import dans le TrustStore PKCS12 certs\chaoslab-truststore.p12 ...
keytool -importcert ^
  -noprompt ^
  -alias chaoslab-node ^
  -storetype PKCS12 ^
  -keystore certs\chaoslab-truststore.p12 ^
  -storepass %PASSWORD% ^
  -file certs\chaoslab-cert.cer

echo.
echo Certificats generes avec succes dans le dossier certs\ :
echo   - certs\chaoslab-keystore.p12
echo   - certs\chaoslab-truststore.p12
echo.
echo Pour activer TLS + HMAC dans votre terminal :
echo   set CHAOSLAB_TLS_ENABLED=true
echo   set CHAOSLAB_KEYSTORE_PATH=certs\chaoslab-keystore.p12
echo   set CHAOSLAB_KEYSTORE_PASSWORD=%PASSWORD%
echo   set CHAOSLAB_TRUSTSTORE_PATH=certs\chaoslab-truststore.p12
echo   set CHAOSLAB_TRUSTSTORE_PASSWORD=%PASSWORD%
echo   set CHAOSLAB_HMAC_ENABLED=true
echo   set CHAOSLAB_HMAC_SECRET=votre-secret-hmac-long-a-changer
endlocal
