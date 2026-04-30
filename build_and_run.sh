#!/bin/bash
# Script de compilation et d'exécution du Simulateur de Trafic
# Prérequis : JDK 17+ installé, commande javac et java disponibles

set -e

echo "=== Simulateur de Trafic – Build Script ==="
echo ""

# Vérification de Java
if ! command -v javac &> /dev/null; then
    echo "❌ Erreur : javac introuvable. Installez JDK 17 ou supérieur."
    echo "   Ubuntu/Debian : sudo apt install openjdk-21-jdk"
    echo "   macOS         : brew install openjdk"
    echo "   Windows       : https://adoptium.net/"
    exit 1
fi

JAVA_VER=$(javac -version 2>&1 | awk '{print $2}' | cut -d. -f1)
echo "✅ Java $JAVA_VER détecté"

# Dossiers
SRC_DIR="src/main/java"
OUT_DIR="out"
JAR_NAME="traffic-simulator.jar"
MAIN_CLASS="com.traffic.Main"

# Nettoyage
rm -rf "$OUT_DIR"
mkdir -p "$OUT_DIR"

# Compilation
echo "🔨 Compilation des sources..."
find "$SRC_DIR" -name "*.java" > sources.txt
javac --enable-preview --release 21 -d "$OUT_DIR" @sources.txt
rm sources.txt
echo "✅ Compilation réussie"

# Création du JAR exécutable
echo "📦 Création du JAR..."
cat > "$OUT_DIR/MANIFEST.MF" << EOF
Manifest-Version: 1.0
Main-Class: $MAIN_CLASS
EOF

jar cfm "$JAR_NAME" "$OUT_DIR/MANIFEST.MF" -C "$OUT_DIR" .
echo "✅ JAR créé : $JAR_NAME"

# Lancement
echo ""
echo "🚀 Lancement de la simulation..."
java --enable-preview -jar "$JAR_NAME"
