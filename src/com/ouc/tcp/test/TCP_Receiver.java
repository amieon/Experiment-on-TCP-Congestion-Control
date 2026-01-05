package com.ouc.tcp.test;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import com.ouc.tcp.client.TCP_Receiver_ADT;
import com.ouc.tcp.message.*;

public class TCP_Receiver extends TCP_Receiver_ADT {

    private TCP_PACKET ackPack;
    private int expectedSequence = 1; // GBN核心：记录下一个严格期待的序号
    private int lastAckSequence = 0;  // 记录最后一次成功接收并确认的序号

    public TCP_Receiver() {
        super();
        super.initTCP_Receiver(this);
    }

    @Override
    public void rdt_recv(TCP_PACKET recvPack) {
        // 1. 检查校验和：识别位错
        if(CheckSum.computeChkSum(recvPack) != recvPack.getTcpH().getTh_sum()) {
            System.out.println("CheckSum Error! Dropping packet. Resending last valid ACK: " + lastAckSequence);
            // 发生位错，直接重发上一个正确的ACK（累积确认逻辑）
            sendAck(lastAckSequence, recvPack);
            return;
        }

        int currentSeq = recvPack.getTcpH().getTh_seq();

        // 2. 检查序号是否是“正好的下一个” (In-order check)
        if(currentSeq == expectedSequence) {
            // 【情况：按序到达】
            System.out.println("Packet " + currentSeq + " received in order. Delivering...");

            // 放入交付队列
            dataQueue.add(recvPack.getTcpS().getData());

            // 更新状态
            lastAckSequence = currentSeq;
            // 序号增加逻辑：根据数据长度增加，确保与Sender同步
            expectedSequence ++;

            // 回复当前的确认
            sendAck(currentSeq, recvPack);
        } else {
            // 【情况：失序到达 (Out-of-order)】
            // GBN 接收方不缓存失序包。如果发了 1, 3，由于 2 没到，3 也会被丢弃
            System.out.println("Out of order packet! Expected: " + expectedSequence + " Got: " + currentSeq);
            System.out.println("Resending last valid ACK: " + lastAckSequence);

            // 即使丢弃了失序包，也要重发上一个正确的 ACK，以此触发发送方的快速响应或超时
            sendAck(lastAckSequence, recvPack);
        }

        // 每 20 组交付一次
        if(dataQueue.size() >= 20) deliver_data();
    }

    // 辅助方法：封装并回复 ACK
    private void sendAck(int ackNum, TCP_PACKET recvPack) {
        tcpH.setTh_ack(ackNum);
        ackPack = new TCP_PACKET(tcpH, tcpS, recvPack.getSourceAddr());
        tcpH.setTh_sum(CheckSum.computeChkSum(ackPack));
        reply(ackPack);
    }

    @Override
    public void deliver_data() {
        File fw = new File("recvData.txt");
        BufferedWriter writer = null;
        try {
            writer = new BufferedWriter(new FileWriter(fw, true));
            while(!dataQueue.isEmpty()) {
                int[] data = (int[])dataQueue.poll();
                for(int i = 0; i < data.length; i++) {
                    writer.write(data[i] + "\n");
                }
                writer.flush();
            }
        } catch (IOException e) {
            e.printStackTrace();
        } finally {
            if (writer != null) {
                try { writer.close(); } catch (IOException e) { e.printStackTrace(); }
            }
        }
    }

    @Override
    public void reply(TCP_PACKET replyPack) {
        // 设置为 0，确保反馈包本身在测试中尽可能不丢失，以便观察数据重传逻辑
        tcpH.setTh_eflag((byte)4);
        client.send(replyPack);
    }
}