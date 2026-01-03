package com.ouc.tcp.test;

import java.util.ArrayList;
import java.util.List;
import java.util.TimerTask;
import com.ouc.tcp.client.TCP_Sender_ADT;
import com.ouc.tcp.client.UDT_Timer;
import com.ouc.tcp.message.*;

public class TCP_Sender extends TCP_Sender_ADT {

    private int base = 1;
    private int nextSeqNum = 1;

    // --- TCP Reno 状态变量 ---
    private double cwnd = 1.0;
    private double ssthresh = 16.0;
    private int dupACKCount = 0;
    private int lastACK = -1;

    private List<TCP_PACKET> senderBuffer = new ArrayList<TCP_PACKET>();
    private UDT_Timer timer;
    private TimerTask reTrans;
    private final Object lock = new Object();

    public TCP_Sender() {
        super();
        super.initTCP_Sender(this);
    }

    @Override
    public void rdt_send(int dataIndex, int[] appData) {
        // 打印发送前的状态
        System.out.println("RENO_SEND: seq=" + nextSeqNum + ", cwnd=" + String.format("%.2f", cwnd) + ", ssthresh=" + ssthresh);

        while (true) {
            synchronized (lock) {
                if (nextSeqNum < base + (int)cwnd) break;
            }
            try { Thread.sleep(5); } catch (InterruptedException e) {}
        }

        TCP_HEADER newHeader = new TCP_HEADER();
        newHeader.setTh_seq(nextSeqNum);
        newHeader.setTh_eflag((byte)7); // 开启综合错误测试
        TCP_SEGMENT newData = new TCP_SEGMENT();
        newData.setData(appData);
        TCP_PACKET tcpPack = new TCP_PACKET(newHeader, newData, destinAddr);
        tcpPack.getTcpH().setTh_sum(CheckSum.computeChkSum(tcpPack));

        synchronized (lock) {
            senderBuffer.add(tcpPack);
            if (base == nextSeqNum) {
                startGBNTimer();
            }
            nextSeqNum++;
        }
        udt_send(tcpPack);
    }

    private void startGBNTimer() {
        if (timer != null) timer.cancel();
        timer = new UDT_Timer();

        TCP_PACKET[] packets;
        synchronized (lock) {
            packets = senderBuffer.toArray(new TCP_PACKET[0]);
        }

        reTrans = new TaskPacketsRetrans(client, packets) {
            @Override
            public void run() {
                synchronized (lock) {
                    // --- Reno 超时处理：与 Tahoe 一致 ---
                    System.out.println("!!! Timeout: Resetting to Slow Start. cwnd=1.0");
                    ssthresh = Math.max(cwnd / 2.0, 2.0);
                    cwnd = 1.0;
                    dupACKCount = 0;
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
                int currentAck = ackQueue.poll();

                if (currentAck >= base) {
                    // --- 情况A：收到新的 ACK (New ACK) ---

                    // 如果我们之前处于快恢复阶段 (dupACKCount >= 3)
                    if (dupACKCount >= 3) {
                        // 退出快恢复：将窗口设置为减半后的门限值，并进入拥塞避免
                        cwnd = ssthresh;
                        dupACKCount = 0;
                        System.out.println("--- Exit Fast Recovery ---");
                    } else {
                        // 正常的窗口增加逻辑
                        if (cwnd < ssthresh) {
                            cwnd += 1.0; // 慢开始
                        } else {
                            cwnd += 1.0 / (int)cwnd; // 拥塞避免
                        }
                    }

                    int ackedCount = currentAck - base + 1;
                    for (int i = 0; i < ackedCount; i++) {
                        if (!senderBuffer.isEmpty()) senderBuffer.remove(0);
                    }
                    base = currentAck + 1;
                    lastACK = currentAck;

                    if (base == nextSeqNum) {
                        if (timer != null) timer.cancel();
                    } else {
                        startGBNTimer();
                    }
                } else if (currentAck == lastACK) {
                    // --- 情况B：收到冗余 ACK (Duplicate ACK) ---
                    dupACKCount++;

                    if (dupACKCount == 3) {
                        // --- RENO 核心：进入快恢复 (Fast Recovery) ---
                        System.out.println("!!! 3 Dup ACKs: Fast Recovery Start.");
                        ssthresh = Math.max(cwnd / 2.0, 2.0);
                        cwnd = ssthresh + 3.0; // 加 3 是因为已经有 3 个包到达接收端并触发了冗余ACK

                        // 快重传窗口中的第一个包
                        if (!senderBuffer.isEmpty()) {
                            udt_send(senderBuffer.get(0));
                        }
                    } else if (dupACKCount > 3) {
                        // 快恢复阶段：每多收到一个冗余ACK，cwnd 暂时增加 1
                        cwnd += 1.0;
                    }
                }
                System.out.println("RECV_ACK: ack=" + currentAck + ", cwnd=" + String.format("%.2f", cwnd) + ", ssthresh=" + ssthresh + ", dupACK=" + dupACKCount);
            }
        }
    }

    @Override
    public void udt_send(TCP_PACKET stcpPack) {
        client.send(stcpPack);
    }

    @Override
    public void recv(TCP_PACKET recvPack) {
        if (CheckSum.computeChkSum(recvPack) != recvPack.getTcpH().getTh_sum()) return;
        ackQueue.add(recvPack.getTcpH().getTh_ack());
        waitACK();
    }
}