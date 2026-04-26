/**
 * 2.1: ACK/NACK
 * Feng Hong; 2015-12-09
 */

package com.ouc.tcp.test;

import com.ouc.tcp.client.*;
import com.ouc.tcp.client.*;
import com.ouc.tcp.message.*;

import java.io.*;
import java.util.TimerTask;

public class TCP_Receiver extends TCP_Receiver_ADT {
    TCP_PACKET ackPack;
    // 接收者窗口

    protected int size = 16;
    protected TCP_PACKET[] window_tcpPacket;
    protected boolean[] window_buffered;

    protected int base;

    void reset(int x){
        window_tcpPacket[x] = null;
        window_buffered[x] = false;
    }

    protected int GETIDX(int sequence) { return sequence % size; }

    TCP_PACKET getPacketToDeliver() {
        if (!window_buffered[GETIDX(base)]) return null;
        TCP_PACKET packet = window_tcpPacket[GETIDX(base)];
        reset(GETIDX(base));
        base += 1;
        return packet;
    }

    private UDT_Timer timer = new UDT_Timer();

    /* 构造函数 */
    public TCP_Receiver() {
        // 调用超类构造函数
        super();
        // 初始化 TCP 接收端
        super.initTCP_Receiver(this);
        this.base = 0;
        this.window_tcpPacket = new TCP_PACKET[size];
        this.window_buffered = new boolean[size];
        for (int i = 0; i < size; i += 1) {
            reset(i);
        }
    }
    private void ToSendAllPacket(TCP_PACKET recvPack){
        TCP_PACKET packet = getPacketToDeliver();
        if(packet == null)return;
        // 提取数据并放入交付队列
        dataQueue.add(packet.getTcpS().getData());
        // 准备 ACK 报文段
        tcpH.setTh_ack(packet.getTcpH().getTh_seq());
        ackPack = new TCP_PACKET(tcpH, tcpS, recvPack.getSourceAddr());
        tcpH.setTh_sum(CheckSum.computeChkSum(ackPack));
        ackPack.setTcpH(tcpH);
        // 获取下一个可交付的数据包
        packet = getPacketToDeliver();
        ToSendAllPacket(recvPack);
    }
    @Override
    // 接收到数据报：检查校验和，设置回复的 ACK 报文段
    public void rdt_recv(TCP_PACKET recvPack) {
        // 校验和检查：若校验失败则丢弃该报文段
        if (CheckSum.computeChkSum(recvPack) != recvPack.getTcpH().getTh_sum()) {
            System.out.println("Error, Discarded.");
            deliver_data();
            return;
        }

        // 将接收到的包放入接收窗口缓冲，获得缓冲处理结果



        int sequence = (recvPack.getTcpH().getTh_seq()+size) / 100;
        boolean bufferResult;
        if (sequence >= base + size || sequence < base) bufferResult = false;
        else{
            window_tcpPacket[GETIDX(sequence)] = recvPack;
            window_buffered[GETIDX(sequence)] = true;
            if (sequence == base) bufferResult = true;
            else bufferResult = false;
        }

        System.out.println("Buffering result: 包 " + recvPack.getTcpH().getTh_seq() + " " + bufferResult);

        // 如果是窗口左沿的数据包，计时 500ms 等到其他包
        if (bufferResult) {
            timer.cancel();
            timer = new UDT_Timer();
            // 处理所有可交付的数据包
            ToSendAllPacket(recvPack);
            // 设置延迟 ACK
            timer.schedule(
                    new TimerTask() {@Override public void run() {reply(ackPack);}}, 500);
        } else {
            reply(ackPack);
        }

        // 交付数据
        System.out.println();
        deliver_data();
    }

    @Override
    public void deliver_data() {
        try (BufferedWriter out = new BufferedWriter(new FileWriter("recvData.txt", true))) {
            processQueue(out);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private void processQueue(BufferedWriter writer) throws IOException {
        int[] batch = dataQueue.poll();
        if (batch == null) return;

        writeBatch(batch, writer);
        processQueue(writer);
    }

    private void writeBatch(int[] values, BufferedWriter w) throws IOException {
        int i = 0;
        while (i < values.length) {
            w.write(values[i] + "\n");
            i++;
        }
        w.flush();
    }

    @Override
    public void reply(TCP_PACKET replyPack) {
        tcpH.setTh_eflag((byte) 7);
        client.send(replyPack);
    }
}



