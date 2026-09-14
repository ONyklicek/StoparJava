#!/bin/sh
# Starts the portable Stopař. Settings are kept beside this file because Stopar.portable is here.
cd "$(dirname "$0")"
exec java -Dfile.encoding=UTF-8 -jar Stopar.jar "$@"
