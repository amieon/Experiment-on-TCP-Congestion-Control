package com.ouc.tcp.test;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.TreeMap;
import java.util.Iterator;
import java.util.Map;
import com.ouc.tcp.client.TCP_Receiver_ADT;
import com.ouc.tcp.message.*;

public class TCP_Receiver extends TCP_Receiver_ADT {

    private TCP_PACKET ackPack;
    private int expectedSequence = 1;
    // SR 核心：使用 TreeMap 缓存失序到达的数据包 (Java 6 语法)
    private TreeMap<Integer, int[]> receiveBuffer = new TreeMap<Integer, int[]>();

    public TCP_Receiver() {
        super();
        super.initTCP_Receiver(this);
    }

    @Override
    public void rdt_recv(TCP_PACKET recvPack) {
        // 1. 检查校验和
        if(CheckSum.computeChkSum(recvPack) != recvPack.getTcpH().getTh_sum()) {
            return;
        }

        int currentSeq = recvPack.getTcpH().getTh_seq();

        // 2. SR 逻辑处理
        if (currentSeq >= expectedSequence) {
            // 如果在接收窗口内，且未缓存过，则缓存它
            if (!receiveBuffer.containsKey(currentSeq)) {
                receiveBuffer.put(currentSeq, recvPack.getTcpS().getData());
            }
            // 无论是否失序，只要收到窗口内的包，就回复该包的具体 ACK (独立确认)
            sendAck(currentSeq, recvPack);

            // 检查是否可以滑动窗口并交付数据
            while (receiveBuffer.containsKey(expectedSequence)) {
                dataQueue.add(receiveBuffer.remove(expectedSequence));
                expectedSequence++;
            }
        } else {
            // 收到的是已经交付过的包，重发该包的 ACK，防止发送方因丢失 ACK 而死锁
            sendAck(currentSeq, recvPack);
        }

        if(dataQueue.size() >= 20) deliver_data();
    }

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
        tcpH.setTh_eflag((byte)4);
        client.send(replyPack);
    }
}