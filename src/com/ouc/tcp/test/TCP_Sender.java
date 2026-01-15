/***************************2.1: ACK/NACK
 **************************** Feng Hong; 2015-12-09*/

package com.ouc.tcp.test;

import com.ouc.tcp.client.TCP_Sender_ADT;
import com.ouc.tcp.message.*;
import com.ouc.tcp.tool.TCP_TOOL;

import java.io.BufferedWriter;
import java.io.FileWriter;
import java.io.IOException;
import java.util.LinkedList;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.LinkedBlockingDeque;

/**
 * TCP Sender (supports cumulative ACK, single retransmission timer, Reno-style fast retransmit/recovery).
 *
 * Notes for this lab framework:
 *  - seq increases by 1 per packet (not by bytes)
 *  - receiver ACK field is "next expected seq" (cumulative)
 */
public class TCP_Sender extends TCP_Sender_ADT {

    // ----- Loss test limiter (optional) -----
    private static final int MAX_PACKETS = 10; // 丢包测试时，只发10个包
    private static int sendCount = 0;
    private static final Object lock = new Object();

    // ----- Sliding window -----
    private static final int WINDOW_SIZE = 8; // receiver window is also 8 in this lab
    private static final int SEQ_SPACE = 16;  // sequence number space (mod 16)

    private int base = 0;        // oldest unACKed seq
    private int nextSeqNum = 0;  // next seq to use

    // sent-but-not-acked packets, in sending order
    private final LinkedBlockingDeque<TCP_PACKET> window = new LinkedBlockingDeque<>();
    // packets waiting to be sent when cwnd/window allows
    private final LinkedList<TCP_PACKET> pending = new LinkedList<>();

    // ----- Congestion control (Reno) -----
    private double cwnd = 1.0;      // in packets
    private int ssthresh = 8;
    private boolean inFastRecovery = false;
    private int dupAckCount = 0;
    private int lastAck = -1;

    // ----- Single retransmission timer (for base) -----
    private final Timer timer = new Timer(true);
    private TimerTask currentTask = null;
    private static final int RTO_MS = 2000;

    // ACK queue (framework delivers ACKs via recv(); we process immediately)
    private final LinkedList<Integer> ackQueue = new LinkedList<>();

    public TCP_Sender() {
        super();
        super.initTCP_Sender(this);
    }

    @Override
    public void rdt_send(int dataIndex, int[] appData) {
        // 丢包测试限流（不影响协议正确性）
        synchronized (lock) {
            if (sendCount >= MAX_PACKETS) {
                System.out.println(">>> [LIMIT] Stop sending after " + MAX_PACKETS + " packets");
                return;
            }
            sendCount++;
        }

        // build packet
        TCP_HEADER hdr = new TCP_HEADER();
        hdr.setTh_seq(nextSeqNum);
        hdr.setTh_ack(0);
        hdr.setTh_eflag((byte) 0);

        TCP_SEGMENT seg = new TCP_SEGMENT(appData);
        TCP_PACKET pkt = new TCP_PACKET(hdr, seg, destinAddr);
        hdr.setTh_sum(CheckSum.computeChkSum(pkt));
        pkt.setTcpH(hdr);

        nextSeqNum = (nextSeqNum + 1) % SEQ_SPACE;

        // enqueue then try send
        pending.add(pkt);
        trySendPackets();
    }

    @Override
    public void udt_send(TCP_PACKET stcpPack) {
        TCP_HEADER hdr = stcpPack.getTcpH();
        hdr.setTh_eflag((byte) 7);
        hdr.setTh_sum(CheckSum.computeChkSum(stcpPack));
        stcpPack.setTcpH(hdr);

        System.out.printf(">>> Sending seq=%d%n", hdr.getTh_seq());
        client.send(stcpPack);
    }

    @Override
    public void recv(TCP_PACKET recvPack) {
        int ack = recvPack.getTcpH().getTh_ack();
        System.out.println("Receive ACK Number: " + ack);

        // checksum verify; if bad, ignore
        if (CheckSum.computeChkSum(recvPack) != recvPack.getTcpH().getTh_sum()) {
            System.out.println(">>> [BAD ACK] checksum mismatch, ignore");
            return;
        }

        ackQueue.add(ack);
        waitACK();
    }

    // process one ACK from queue
    public void waitACK() {
        Integer ackObj = ackQueue.poll();
        if (ackObj == null) return;

        int ack = ackObj;

        // new ACK? (cumulative ack = next expected)
        if (lastAck == -1) {
            lastAck = ack;
            dupAckCount = 0;
            onNewAckAdvance(ack);
            return;
        }

        if (ack == lastAck) {
            handleDupAck(ack);
            return;
        }

        // ack advanced (consider modular compare)
        if (isGreaterThan(ack, lastAck)) {
            dupAckCount = 0;
            if (inFastRecovery) {
                // exit fast recovery
                cwnd = ssthresh;
                inFastRecovery = false;
            } else {
                // slow start / congestion avoidance
                if (cwnd < ssthresh) cwnd += 1.0;
                else cwnd += 1.0 / cwnd;
            }

            lastAck = ack;
            onNewAckAdvance(ack);
        }
    }

    private void onNewAckAdvance(int ack) {
        // slide window: remove all packets with seq < ack in modular sense
        while (!window.isEmpty()) {
            int seq0 = window.peekFirst().getTcpH().getTh_seq();
            if (seq0 == ack) break;
            // seq0 is cumulatively ACKed
            window.pollFirst();
            base = (base + 1) % SEQ_SPACE;
        }

        // restart timer for new base
        if (window.isEmpty()) {
            stopTimer();
        } else {
            restartTimer();
        }

        // try send more (window opened or cwnd increased)
        trySendPackets();

        logState("NEW_ACK", ack);
    }

    private void handleDupAck(int ack) {
        dupAckCount++;
        System.out.println(">>> [DUP ACK] count=" + dupAckCount);

        if (dupAckCount == 3 && !inFastRecovery) {
            // fast retransmit
            ssthresh = Math.max(2, (int) Math.floor(cwnd / 2.0));
            cwnd = ssthresh + 3; // inflate
            inFastRecovery = true;

            fastRetransmit(ack);
            logState("FAST_RETX", ack);

        } else if (dupAckCount > 3 && inFastRecovery) {
            // each additional dupACK inflates cwnd by 1 packet and try send new data
            cwnd += 1.0;
            trySendPackets();
            logState("FAST_RECOVERY", ack);
        }
    }

    private void fastRetransmit(int ack) {
        // receiver ACK is "next expected seq", so missing packet seq == ack
        int expectedSeq = ack;

        for (TCP_PACKET p : window) {
            if (p.getTcpH().getTh_seq() == expectedSeq) {
                System.out.println(">>> [FAST RETX] retransmit seq=" + expectedSeq);
                udt_send(p);
                restartTimer(); // keep single timer for base
                break;
            }
        }
    }

    private void trySendPackets() {
        int cwndPkts = (int) Math.floor(cwnd);
        int allowed = Math.min(WINDOW_SIZE, Math.max(1, cwndPkts));

        while (!pending.isEmpty() && window.size() < allowed) {
            TCP_PACKET pkt = pending.removeFirst();
            window.offerLast(pkt);
            udt_send(pkt);

            // start timer if window was empty before adding
            if (window.size() == 1) {
                restartTimer();
            }
        }
    }

    // ----- Timer helpers -----
    private void restartTimer() {
        stopTimer();
        currentTask = new TimerTask() {
            @Override
            public void run() {
                handleTimeout();
            }
        };
        timer.schedule(currentTask, RTO_MS);
    }

    private void stopTimer() {
        if (currentTask != null) {
            currentTask.cancel();
            currentTask = null;
        }
    }

    private void handleTimeout() {
        if (window.isEmpty()) return;

        System.out.println(">>> [TIMEOUT] base seq=" + window.peekFirst().getTcpH().getTh_seq());

        // Tahoe/Reno common timeout reaction
        ssthresh = Math.max(2, (int) Math.floor(cwnd / 2.0));
        cwnd = 1.0;
        inFastRecovery = false;
        dupAckCount = 0;

        // retransmit oldest unACKed packet (single timer)
        TCP_PACKET p = window.peekFirst();
        if (p != null) {
            udt_send(p);
        }
        restartTimer();

        logState("TIMEOUT", lastAck);
    }

    // ----- Utility -----
    private boolean isGreaterThan(int a, int b) {
        int diff = a - b;
        return diff > 0 && diff < SEQ_SPACE / 2;
    }

    private void logState(String tag, int ack) {
        String msg = "TIME=" + System.currentTimeMillis() +
                " | " + tag +
                " | ACK=" + ack +
                " | cwnd=" + String.format("%.2f", cwnd) +
                " | ssthresh=" + ssthresh +
                " | state=" + (inFastRecovery ? "FastRecovery" : (cwnd < ssthresh ? "SlowStart" : "CongAvoid"));
        log(msg);
    }

    private void log(String msg) {
        // write to relative path (avoid hard-coded drive letters)
        String logPath = "Sender_Log.txt";
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(logPath, true))) {
            writer.write(msg);
            writer.newLine();
        } catch (IOException ignored) {
        }
    }
}
