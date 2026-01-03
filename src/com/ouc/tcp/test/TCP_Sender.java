package com.ouc.tcp.test;

import java.util.ArrayList;
import java.util.List;
import java.util.TimerTask;
import com.ouc.tcp.client.TCP_Sender_ADT;
import com.ouc.tcp.client.UDT_Timer;
import com.ouc.tcp.message.*;

public class TCP_Sender extends TCP_Sender_ADT {

    private int base = 1;           // 窗口基序号
    private int nextSeqNum = 1;     // 下一个待发送序号
    private final int N = 8;        // 窗口大小
    private List<TCP_PACKET> senderBuffer = new ArrayList<TCP_PACKET>(); // 发送缓存

    private UDT_Timer timer;
    private TimerTask reTrans; // 使用父类声明，增加灵活性

    public TCP_Sender() {
        super();
        super.initTCP_Sender(this);
    }

    private final Object lock = new Object();

    @Override
    public void rdt_send(int dataIndex, int[] appData) {
        // 1. 检查窗口 (加锁并加入 sleep 防止死锁)
        while (true) {
            synchronized (lock) {
                if (nextSeqNum < base + N) break;
            }
            try { Thread.sleep(5); } catch (InterruptedException e) {}
        }

        // 2. 打包 (注意：一定要 new 对象，防止引用覆盖)
        TCP_HEADER newHeader = new TCP_HEADER();
        newHeader.setTh_seq(nextSeqNum);
        newHeader.setTh_eflag((byte)0);
        TCP_SEGMENT newData = new TCP_SEGMENT();
        newData.setData(appData);
        TCP_PACKET tcpPack = new TCP_PACKET(newHeader, newData, destinAddr);
        tcpPack.getTcpH().setTh_sum(CheckSum.computeChkSum(tcpPack));

        // 3. 存入缓存并发送 (必须加锁)
        synchronized (lock) {
            senderBuffer.add(tcpPack);
            // 如果是窗口第一个包，启动计时器
            if (base == nextSeqNum) {
                startGBNTimer();
            }
            nextSeqNum++;
        }
        udt_send(tcpPack);
    }

    // 辅助方法：启动或重启 GBN 计时器

    private void startGBNTimer() {
        if (timer != null) timer.cancel();
        timer = new UDT_Timer();

        // 转换时也要在锁内，确保 packets 数组是那一瞬间缓存的真实镜像
        TCP_PACKET[] packets;
        synchronized (lock) {
            packets = senderBuffer.toArray(new TCP_PACKET[0]);
        }

        reTrans = new TaskPacketsRetrans(client, packets);
        timer.schedule(reTrans, 3000, 3000);
    }

    @Override
    public void udt_send(TCP_PACKET stcpPack) {
        // 直接发送已经打包好的 stcpPack
        client.send(stcpPack);
    }

    @Override
    public void waitACK() {
        synchronized (lock) { // 必须加锁
            if(!ackQueue.isEmpty()){
                int currentAck = ackQueue.poll();
                if (currentAck >= base) {
                    // 滑动窗口：从缓存移除已确认的包
                    int ackedCount = currentAck - base + 1;
                    for (int i = 0; i < ackedCount; i++) {
                        if (!senderBuffer.isEmpty()) senderBuffer.remove(0);
                    }
                    base = currentAck + 1;

                    // 重置计时器
                    if (base == nextSeqNum) {
                        if (timer != null) timer.cancel();
                    } else {
                        startGBNTimer();
                    }
                }
            }
        }
    }


    @Override
    public void recv(TCP_PACKET recvPack) {
        // 校验反馈包
        if (CheckSum.computeChkSum(recvPack) != recvPack.getTcpH().getTh_sum()) {
            return;
        }
        ackQueue.add(recvPack.getTcpH().getTh_ack());
        waitACK();
    }
}