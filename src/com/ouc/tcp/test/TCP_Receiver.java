/***************************2.1: ACK/NACK*****************/
/***** Feng Hong; 2015-12-09******************************/
package com.ouc.tcp.test;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.net.InetAddress;
import java.util.TimerTask;

import com.ouc.tcp.client.TCP_Receiver_ADT;
import com.ouc.tcp.client.UDT_Timer;
import com.ouc.tcp.message.*;

/**
 * TCP Receiver (cumulative ACK = next expected seq, with out-of-order buffering).
 */
public class TCP_Receiver extends TCP_Receiver_ADT {

    private static final int RECV_WINDOW = 8; // 接收窗口
    private static final int SEQ_SPACE = 16;  // 序列号空间大小（mod 16）

    private int expected = 0; // next expected seq (cumulative ACK)
    private final boolean[] received = new boolean[SEQ_SPACE];
    private final TCP_SEGMENT[] buffer = new TCP_SEGMENT[SEQ_SPACE];

    private InetAddress senderAddr;

    // delayed ACK
    private UDT_Timer timer = new UDT_Timer();
    private boolean delayedAckPending = false;
    private static final int DELAY_ACK_MS = 500;

    public TCP_Receiver() {
        super();
        super.initTCP_Receiver(this);

        for (int i = 0; i < SEQ_SPACE; i++) {
            received[i] = false;
            buffer[i] = null;
        }
    }

    @Override
    public void rdt_recv(TCP_PACKET recvPack) {
        this.senderAddr = recvPack.getSourceAddr();

        // checksum verify
        if (CheckSum.computeChkSum(recvPack) != recvPack.getTcpH().getTh_sum()) {
            // bad packet: drop, send duplicate ACK of current expected
            sendAck(expected);
            return;
        }

        int seq = recvPack.getTcpH().getTh_seq();

        // check if seq within receive window [expected, expected+RECV_WINDOW)
        int diff = (seq - expected + SEQ_SPACE) % SEQ_SPACE;
        if (diff >= RECV_WINDOW) {
            // out of window (too old or too new): send duplicate ACK
            sendAck(expected);
            return;
        }

        // buffer if not already received
        int idx = seq % SEQ_SPACE;
        if (!received[idx]) {
            buffer[idx] = recvPack.getTcpS();
            received[idx] = true;
        }

        // if we got the expected seq, deliver as much as possible
        if (seq == expected) {
            while (received[expected % SEQ_SPACE]) {
                TCP_SEGMENT seg = buffer[expected % SEQ_SPACE];
                dataQueue.add(seg.getData());
                received[expected % SEQ_SPACE] = false;
                buffer[expected % SEQ_SPACE] = null;
                expected = (expected + 1) % SEQ_SPACE;
            }

            // delayed ACK policy:
            // - first time: delay one ACK
            // - if another in-order advancement happens before timer fires: send immediately
            if (!delayedAckPending) {
                delayedAckPending = true;
                scheduleDelayedAck();
            } else {
                cancelDelayedAck();
                delayedAckPending = false;
                sendAck(expected);
            }
        } else {
            // out-of-order within window: immediate duplicate ACK helps fast retransmit
            sendAck(expected);
        }
    }

    private void scheduleDelayedAck() {
        cancelDelayedAck();
        timer = new UDT_Timer();
        timer.schedule(new TimerTask() {
            @Override
            public void run() {
                sendAck(expected);
                delayedAckPending = false;
            }
        }, DELAY_ACK_MS);
    }

    private void cancelDelayedAck() {
        try {
            timer.cancel();
        } catch (Exception ignored) {
        }
    }

    private void sendAck(int ackNum) {
        tcpH.setTh_ack(ackNum);
        TCP_PACKET ackPkt = new TCP_PACKET(tcpH, new TCP_SEGMENT(new int[0]), senderAddr);
        tcpH.setTh_sum(CheckSum.computeChkSum(ackPkt));
        reply(ackPkt);
    }

    @Override
    //交付数据（将数据写入文件）；不需要修改
    public void deliver_data() {
        File fw = new File("recvData.txt");
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(fw, true))) {
            while (!dataQueue.isEmpty()) {
                int[] data = dataQueue.poll();
                for (int v : data) {
                    writer.write(v + "\n");
                }
                writer.flush();
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    @Override
    public void reply(TCP_PACKET replyPack) {
        tcpH.setTh_eflag((byte) 7);
        client.send(replyPack);
    }
}
