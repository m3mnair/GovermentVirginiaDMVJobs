#!/bin/sh
cd "$(dirname "$0")"
mvn -q -DskipTests package
exec java -jar target/govermentvirginiadmvjobs.jar
