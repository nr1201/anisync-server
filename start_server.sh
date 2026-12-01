#!/bin/bash
cd /home/alexlee1201/anisync-server
fuser -k 8080/tcp
pkill -f ngrok
nohup ./gradlew bootRun > app.log 2>&1 &
sleep 5
nohup ngrok http 8080 > ngrok.log 2>&1 &
