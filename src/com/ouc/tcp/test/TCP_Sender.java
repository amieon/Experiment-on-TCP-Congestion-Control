package com.ouc.tcp.test;

import java.io.*;
import java.util.ArrayList;
import java.util.List;
import java.util.TimerTask;
import java.util.Collections;
import com.ouc.tcp.client.TCP_Sender_ADT;
import com.ouc.tcp.client.UDT_Timer;
import com.ouc.tcp.message.*;

public class TCP_Sender extends TCP_Sender_ADT {
    private int base = 1;
    private int nextSeqNum = 1;
    private double cwnd = 1.0;
    private double ssthresh = 16.0;

    // 缓存已发送但未被 ACK 的包
    private List<TCP_PACKET> senderBuffer = Collections.synchronizedList(new ArrayList<TCP_PACKET>());
    // 记录包是否被确认 (SR 关键)
    private List<Boolean> ackedStatus = Collections.synchronizedList(new ArrayList<Boolean>());

    private UDT_Timer timer;
    private TimerTask reTrans;
    private final Object lock = new Object();

    public TCP_Sender() {
        super();
        super.initTCP_Sender(this);
    }

    @Override
    public void rdt_send(int dataIndex, int[] appData) {
        // 检查发送窗口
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
        tcpPack.getTcpH().setTh_sum(CheckSum.computeChkSum(tcpPack));

        synchronized (lock) {
            senderBuffer.add(tcpPack);
            ackedStatus.add(false); // 初始为未确认
            if (base == nextSeqNum) startSRTimer();
            nextSeqNum++;
        }
        udt_send(tcpPack);
    }

    private void startSRTimer() {
        if (timer != null) timer.cancel();
        timer = new UDT_Timer();

        reTrans = new TimerTask() {
            @Override
            public void run() {
                synchronized (lock) {
                    if (!senderBuffer.isEmpty()) {
                        // SR 超时只重传 base 指向的那个未确认的包
                        udt_send(senderBuffer.get(0));
                        // 拥塞控制调整
                        ssthresh = Math.max(cwnd / 2.0, 2.0);
                        cwnd = 1.0;
                    }
                }
            }
        };
        timer.schedule(reTrans, 3000, 3000);
    }

    @Override
    public void waitACK() {
        synchronized (lock) {
            if(!ackQueue.isEmpty()){
                int currentAck = (Integer)ackQueue.poll();

                // 找到 ACK 对应的包在 buffer 中的索引
                int index = currentAck - base;
                if (index >= 0 && index < ackedStatus.size()) {
                    ackedStatus.set(index, true); // 标记该包已收到

                    // 如果确认的是 base 包，则滑动窗口
                    while (!ackedStatus.isEmpty() && ackedStatus.get(0)) {
                        ackedStatus.remove(0);
                        senderBuffer.remove(0);
                        base++;

                        // 拥塞控制：滑动时增加窗口
                        if (cwnd < ssthresh) cwnd += 1.0;
                        else cwnd += 1.0 / (int)cwnd;
                    }

                    if (base == nextSeqNum) {
                        if (timer != null) timer.cancel();
                    } else {
                        startSRTimer(); // 为新的 base 包计时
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