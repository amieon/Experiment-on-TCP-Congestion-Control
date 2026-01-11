package com.ouc.tcp.test;

import java.io.*;
import java.util.ArrayList;
import java.util.List;
import java.util.TimerTask;
import com.ouc.tcp.client.TCP_Sender_ADT;
import com.ouc.tcp.client.UDT_Timer;
import com.ouc.tcp.message.*;

public class TCP_Sender extends TCP_Sender_ADT {
    private int base = 1;
    private int nextSeqNum = 1;

    private double cwnd = 1.0;
    private double ssthresh = 16.0;
    private int dupACKCount = 0;
    private int lastACK = -1;

    // --- 传输轮次逻辑控制 ---
    private int roundCount = 0;
    private int roundBoundary = 1;

    private List senderBuffer = new ArrayList();
    private UDT_Timer timer;
    private TimerTask reTrans;
    private final Object lock = new Object();
    private PrintWriter logWriter;

    public TCP_Sender() {
        super();
        super.initTCP_Sender(this);
        try {
            // 性能优化：全局持有流，防止 I/O 阻塞导致卡死
            logWriter = new PrintWriter(new BufferedWriter(new FileWriter("tahoe_round_data.csv", false)));
            logWriter.println("Round,cwnd,ssthresh,Type");
        } catch (IOException e) { e.printStackTrace(); }
    }

    private void logStatus(String type) {
        if (logWriter != null) {
            logWriter.println(roundCount + "," + cwnd + "," + ssthresh + "," + type);
            logWriter.flush();
        }
    }

    @Override
    public void rdt_send(int dataIndex, int[] appData) {
        while (true) {
            synchronized (lock) {
                if (nextSeqNum < base + (int)cwnd) break;
            }
            try { Thread.sleep(5); } catch (InterruptedException e) {}
        }

        TCP_HEADER newHeader = new TCP_HEADER();
        newHeader.setTh_seq(nextSeqNum);
        newHeader.setTh_eflag((byte)4);
        TCP_SEGMENT newData = new TCP_SEGMENT();
        newData.setData(appData);
        TCP_PACKET tcpPack = new TCP_PACKET(newHeader, newData, destinAddr);
        tcpPack.getTcpH().setTh_sum(CheckSum.computeChkSum(tcpPack)); //

        synchronized (lock) {
            senderBuffer.add(tcpPack);
            if (base == nextSeqNum) startGBNTimer();
            nextSeqNum++;
        }
        udt_send(tcpPack);
    }

    private void startGBNTimer() {
        if (timer != null) timer.cancel();
        timer = new UDT_Timer();
        TCP_PACKET[] packets;
        synchronized (lock) {
            packets = (TCP_PACKET[])senderBuffer.toArray(new TCP_PACKET[0]);
        }
        reTrans = new TaskPacketsRetrans(client, packets) { //
            @Override
            public void run() {
                synchronized (lock) {
                    ssthresh = Math.max(cwnd / 2.0, 2.0);
                    cwnd = 1.0; // Tahoe 超时回1
                    dupACKCount = 0;
                    roundCount++;
                    roundBoundary = nextSeqNum;
                    logStatus("Timeout");
                }
                super.run();
            }
        };
        timer.schedule(reTrans, 3000, 3000);
    }

    @Override
    public void waitACK() {
        synchronized (lock) {
            if(!ackQueue.isEmpty()){
                int currentAck = (Integer)ackQueue.poll();
                if (currentAck >= base) {
                    // --- 轮次更新逻辑 ---
                    if (currentAck >= roundBoundary) {
                        roundCount++;
                        roundBoundary = nextSeqNum;
                    }

                    if (cwnd < ssthresh) cwnd += 1.0; // 慢开始
                    else cwnd += 1.0 / (int)cwnd;    // 拥塞避免

                    int ackedCount = currentAck - base + 1;
                    for (int i = 0; i < ackedCount; i++) {
                        if (!senderBuffer.isEmpty()) senderBuffer.remove(0);
                    }
                    base = currentAck + 1;
                    lastACK = currentAck;
                    dupACKCount = 0;

                    if (base == nextSeqNum) {
                        if (timer != null) timer.cancel();
                    } else {
                        startGBNTimer();
                    }
                    logStatus("NewACK");
                } else if (currentAck == lastACK) {
                    dupACKCount++;
                    if (dupACKCount == 3) {
                        ssthresh = Math.max(cwnd / 2.0, 2.0);
                        cwnd = ssthresh + 3.0; // ← 关键改进：不设为 1！
                        udt_send(senderBuffer.get(0)); // 快重传
                        roundCount++;
                        roundBoundary = nextSeqNum;
                        logStatus("3DupACKs");
                        if (timer != null) timer.cancel();
                        startGBNTimer();
                        if (!senderBuffer.isEmpty()) udt_send((TCP_PACKET)senderBuffer.get(0));
                    }
                    else if (dupACKCount > 3) {
                        cwnd += 1.0; // 每多一个冗余 ACK，窗口临时 +1
                    }
                }

            }
        }
    }

    @Override public void udt_send(TCP_PACKET stcpPack) { client.send(stcpPack); }
    @Override public void recv(TCP_PACKET recvPack) {
        if (CheckSum.computeChkSum(recvPack) != recvPack.getTcpH().getTh_sum()) return;
        ackQueue.add(recvPack.getTcpH().getTh_ack());
        waitACK();
    }
}