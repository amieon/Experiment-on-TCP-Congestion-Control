package com.ouc.tcp.test;

import com.ouc.tcp.client.TCP_Sender_ADT;
import com.ouc.tcp.client.UDT_RetransTask;
import com.ouc.tcp.client.UDT_Timer;
import com.ouc.tcp.message.*;

public class TCP_Sender extends TCP_Sender_ADT {

    private TCP_PACKET tcpPack;	// 待发送的TCP数据报
    private volatile int flag = 0; // 0表示等待ACK，1表示收到正确ACK

    /* 构造函数 */
    public TCP_Sender() {
        super();
        super.initTCP_Sender(this);
    }

    private UDT_Timer timer; // 计时器
    private UDT_RetransTask reTrans; // 重传任务

    @Override
    public void rdt_send(int dataIndex, int[] appData) {
        // 1. 打包及计算校验和 (同前)
        tcpH.setTh_seq(dataIndex * appData.length + 1);
        tcpS.setData(appData);
        tcpPack = new TCP_PACKET(tcpH, tcpS, destinAddr);
        tcpH.setTh_sum(CheckSum.computeChkSum(tcpPack));
        tcpPack.setTcpH(tcpH);

        // 2. 发送数据
        flag = 0;
        udt_send(tcpPack);

        // 3. 【RDT 3.0 新增】：启动计时器
        // 创建一个新的重传任务和计时器
        timer = new UDT_Timer();
        reTrans = new UDT_RetransTask(client, tcpPack);
        // 每隔 3000ms (3秒) 执行一次重传任务，直到计时器被取消
        timer.schedule(reTrans, 3000, 3000);

        // 4. 等待 ACK
        while (flag == 0);
    }

    @Override
    public void udt_send(TCP_PACKET stcpPack) {
        // eFlag设置为0，表示发送方不主动构造错误，错误由Server模拟产生
        tcpH.setTh_eflag((byte)7);
        client.send(stcpPack);
    }

    @Override
    public void waitACK() {
        if(!ackQueue.isEmpty()){
            int currentAck = ackQueue.poll();

            // RDT 2.2 逻辑：只有确认号严格等于当前发送的序号才算成功
            if (currentAck == tcpPack.getTcpH().getTh_seq()){
                System.out.println("New ACK Received: " + currentAck);
                flag = 1; // 收到正确ACK，跳转状态
            } else {
                // 如果收到的是之前的旧 ACK（冗余确认），视同 NAK
                System.out.println("Duplicate/Old ACK " + currentAck + " received. Retransmitting: " + tcpPack.getTcpH().getTh_seq());
                udt_send(tcpPack);
                // flag 保持为 0，继续循环等待
            }
        }
    }

    @Override
    public void recv(TCP_PACKET recvPack) {
        // 1. 检查校验和
        if (CheckSum.computeChkSum(recvPack) != recvPack.getTcpH().getTh_sum()) {
            System.out.println("Corrupted ACK received. Do nothing, wait for timeout.");
            return; // RDT 3.0 中，收到坏包通常不行动，等超时即可
        }

        int currentAck = recvPack.getTcpH().getTh_ack();

        // 2. 检查序号是否是当前等待的
        if (currentAck == tcpPack.getTcpH().getTh_seq()) {
            System.out.println("ACK Received: " + currentAck);

            // 【RDT 3.0 核心】：收到正确 ACK 后，必须手动停止计时器
            if (timer != null) {
                timer.cancel();
            }

            flag = 1; // 允许发送下一包
        } else {
            System.out.println("Old/Duplicate ACK. Ignore and wait for timeout.");
        }
    }
}