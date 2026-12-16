#!/usr/bin/env bash
set -e

# Detect javac
if [ -n "$JAVA_HOME" ] && [ -f "$JAVA_HOME/bin/javac" ]; then
    JAVAC_CMD="$JAVA_HOME/bin/javac"
elif command -v javac >/dev/null 2>&1; then
    JAVAC_CMD="javac"
else
    echo "Error: javac not found."
    exit 1
fi

echo "[NAGRIQ] Compiling Java backend using $JAVAC_CMD..."
mkdir -p bin
$JAVAC_CMD -encoding UTF-8 -cp ".:lib/*" -d bin *.java
echo "✅ [SUCCESS] Backend compiled successfully into bin/ with JDBC support!"
