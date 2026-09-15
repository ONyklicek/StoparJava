#!/bin/sh
# Starts the portable Stopař. Settings are kept beside this file because Stopar.portable is here.
cd "$(dirname "$0")"
# The parallel collector is what Java 8 already uses; newer Java defaults to G1, which costs a search
# 5-20 % more. Every Java from 8 on knows the option.
exec java -XX:+UseParallelGC -Dfile.encoding=UTF-8 -jar Stopar.jar "$@"
