package com.ouc.tcp.test;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;

import com.ouc.tcp.client.TCP_Receiver_ADT;
import com.ouc.tcp.message.*;
import com.ouc.tcp.tool.TCP_TOOL;

public class TCP_Receiver extends TCP_Receiver_ADT {

    private TCP_PACKET ackPack;	// 回复的反馈报文段
    // 记录期望接收的下一个序号
    // 注意：根据实验环境，第一个包序号可能是1或者0，请与你的Sender保持一致
    int expectedSequence = 1;

    public TCP_Receiver() {
        super();
        super.initTCP_Receiver(this);
    }
    // 增加一个变量记录上一个成功发送的确认号
    int lastAckSequence = 0; // 假设第一个包从1开始，初始设为0

    @Override
    public void rdt_recv(TCP_PACKET recvPack) {
        // 1. 检查校验和
        if(CheckSum.computeChkSum(recvPack) != recvPack.getTcpH().getTh_sum()) {
            // 【情况1：位错】不再发-1，而是重发上一次的成功ACK
            System.out.println("CheckSum Error! Resending last valid ACK: " + lastAckSequence);
            tcpH.setTh_ack(lastAckSequence);
        } else {
            int currentSeq = recvPack.getTcpH().getTh_seq();

            // 2. 检查序号
            if(currentSeq == expectedSequence) {
                // 【情况2：正确且匹配】
                System.out.println("Packet " + currentSeq + " Received correctly.");
                tcpH.setTh_ack(currentSeq);
                lastAckSequence = currentSeq; // 更新最后一次成功的序号

                dataQueue.add(recvPack.getTcpS().getData());
                expectedSequence += recvPack.getTcpS().getData().length; // TCP风格：序号增加长度
            } else {
                // 【情况3：重复包】
                System.out.println("Duplicate/Out of order Packet. Resending last valid ACK: " + lastAckSequence);
                tcpH.setTh_ack(lastAckSequence);
            }
        }

        // 统一生成并回复 ACK
        ackPack = new TCP_PACKET(tcpH, tcpS, recvPack.getSourceAddr());
        tcpH.setTh_sum(CheckSum.computeChkSum(ackPack));
        reply(ackPack);

        if(dataQueue.size() >= 20) deliver_data();
    }

    @Override
    public void deliver_data() {
        File fw = new File("recvData.txt");
        BufferedWriter writer = null;

        try {
            // Java 6 兼容的写法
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
        tcpH.setTh_eflag((byte)1); // 接收方反馈不设置错误
        client.send(replyPack);
    }
}