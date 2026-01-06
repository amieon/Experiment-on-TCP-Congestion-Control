# 		计算机网络大作业报告

​			**学号：23020007002 	姓名：洞洞拐	专业：软件工程	年级：23级**



[gitee链接](https://gitee.com/HELLO-050601/computer-network-homework.git)



## 结合代码和LOG文件分析针对每个项目举例说明解决效果(17分)

### RDT.2.1：

信道上会出现位错（发送方和接收方发送的包都有可能出现位错）

对于接收方，如果收到的包有位错，则向接收方发送否认，如果收到的包是重复的包，则向接收方发出重复确认。

对于发送方，如果收到了接收方的确认或者是重复确认，都可以继续发送下一个包。如果收到了接收方的否认，则重传当前的包，等待接收方发送确认。接收方可以通过序号判断包是否重复。

####  实现校验和和计算（`CheckSum`类）

```java
package com.ouc.tcp.test;

import java.util.zip.CRC32;

import com.ouc.tcp.message.TCP_HEADER;
import com.ouc.tcp.message.TCP_PACKET;

public class CheckSum {

    /*计算TCP报文段校验和：只需校验TCP首部中的seq、ack和sum，以及TCP数据字段*/
    public static short computeChkSum(TCP_PACKET tcpPack) {
        int checkSum = 0;
        TCP_HEADER header=tcpPack.getTcpH();
        int[] data=tcpPack.getTcpS().getData();

        // 1. 校验首部中的 seq (32位，拆分成两个16位累加)
        int seq = header.getTh_seq();
        checkSum += (seq >> 16) & 0xFFFF; // 高16位
        checkSum += seq & 0xFFFF;         // 低16位

        // 2. 校验首部中的 ack (32位，拆分成两个16位累加)
        int ack = header.getTh_ack();
        checkSum += (ack >> 16) & 0xFFFF; // 高16位
        checkSum += ack & 0xFFFF;         // 低16位

        checkSum += 0;
        if (data != null) {
            for (int i = 0; i < data.length; i++) {
                int val = data[i];
                // 同样将 32 位数据拆分成两个 16 位累加
                checkSum += (val >> 16) & 0xFFFF;
                checkSum += val & 0xFFFF;
            }
        }

        while ((checkSum >> 16) != 0) {
            checkSum = (checkSum & 0xFFFF) + (checkSum >> 16);
        }

        return (short) checkSum;
    }

}
```

我们首先从`toPack`中分别提取出`seq`、`ack`和`data`。这些是TCP报文中我们需要防止出错的部分。因为TCP校验是以16位为单位进行计算的，而我们的数据（`seq`、`ack`和`data`）是32位的`int`，所以我们需要通过位操作将他们拆成两个16位的块。

然后将所有16位的块累加。然后我们进行一个回卷处理，这是反码求和的核心。如果累加结果超过了 16 位，最高位的进位不能丢弃，必须加回到最低位。最后我们将得到的16位数据进行取反。

#### 接收方

```java
public void rdt_recv(TCP_PACKET recvPack) {
        // 1. 检查校验和：计算出的校验和是否与报文首部中的校验和一致
        if(CheckSum.computeChkSum(recvPack) != recvPack.getTcpH().getTh_sum()) {
            // 【情况1：数据损坏】
            System.out.println("CheckSum Error! Sending NAK for packet.");

            // 设置确认号为 -1 表示 NAK (这是该实验系统的惯例)
            tcpH.setTh_ack(-1);
            ackPack = new TCP_PACKET(tcpH, tcpS, recvPack.getSourceAddr());
            tcpH.setTh_sum(CheckSum.computeChkSum(ackPack));
            reply(ackPack);

        } else {
            // 【校验和正确】
            int currentSeq = recvPack.getTcpH().getTh_seq();

            // 2. 检查序号是否匹配 (处理重复包逻辑)
            if(currentSeq == expectedSequence) {
                // 【情况2：正确且序号匹配】
                System.out.println("Packet " + currentSeq + " Received correctly.");

                // 发送 ACK (确认号设为收到的序号)
                tcpH.setTh_ack(currentSeq);
                ackPack = new TCP_PACKET(tcpH, tcpS, recvPack.getSourceAddr());
                tcpH.setTh_sum(CheckSum.computeChkSum(ackPack));
                reply(ackPack);

                // 只有序号正确且不重复，才放入队列
                dataQueue.add(recvPack.getTcpS().getData());
                expectedSequence++; // 更新期望序号
            } else {
                // 【情况3：正确但序号不匹配 (重复包)】
                // 这说明发送方没收到上一个 ACK，所以重传了
                System.out.println("Duplicate Packet " + currentSeq + " received. Resending ACK.");

                // 必须重发 ACK，告知发送方这个包我已经拿到了
                tcpH.setTh_ack(currentSeq);
                ackPack = new TCP_PACKET(tcpH, tcpS, recvPack.getSourceAddr());
                tcpH.setTh_sum(CheckSum.computeChkSum(ackPack));
                reply(ackPack);

                // 注意：这里不要 sequence++，也不要 dataQueue.add
            }
        }

        System.out.println("Next Expected Sequence: " + expectedSequence);

        // 交付数据（每20组数据交付一次）
        if(dataQueue.size() >= 20) {
            deliver_data();
        }
    }
```

对于接受到的每一个包，我们首先计算它的校验和。

第一种情况——数据损坏：那么我们就返回一个ack为-1（表示NACK）；

第二种情况——正确且序号匹配：返回一个ack值等于当前接收到的包的seq值，并新建一个数据包，计算校验和，将该数据包返回给接收方，将本次接收到的包插入data队列准备交付；

第三种情况——正确但序号不匹配：这表明这是一个重复包，表明发送方没有收到上一个ACK，所以我们必须重传ACK来告诉发送方我们收到了这个包。

#### 发送方

```java
package com.ouc.tcp.test;

import com.ouc.tcp.client.TCP_Sender_ADT;
import com.ouc.tcp.message.*;

public class TCP_Sender extends TCP_Sender_ADT {

    private TCP_PACKET tcpPack;	// 待发送的TCP数据报
    private volatile int flag = 0; // 0表示等待ACK，1表示收到正确ACK

    /* 构造函数 */
    public TCP_Sender() {
        super();
        super.initTCP_Sender(this);
    }

    @Override
    public void rdt_send(int dataIndex, int[] appData) {
        // 1. 生成TCP数据报
        tcpH.setTh_seq(dataIndex * appData.length + 1); // 字节流序号
        tcpS.setData(appData);
        tcpPack = new TCP_PACKET(tcpH, tcpS, destinAddr);

        // 2. 计算并设置校验和
        tcpH.setTh_sum(CheckSum.computeChkSum(tcpPack));
        tcpPack.setTcpH(tcpH);

        // 3. 发送数据
        flag = 0; // 重置标志位
        udt_send(tcpPack);

        // 4. 等待ACK (忙等待，直到recv方法将其改为1)
        while (flag == 0);
    }

    @Override
    public void udt_send(TCP_PACKET stcpPack) {
        // eFlag设置为0，表示发送方不主动构造错误，错误由Server模拟产生
        tcpH.setTh_eflag((byte)0);
        client.send(stcpPack);
    }

    @Override
    public void waitACK() {
        // 在这个实验架构中，waitACK的逻辑可以直接写在recv中
        // 或者被recv调用。我们保持原样，由recv调用。
        if(!ackQueue.isEmpty()){
            int currentAck = ackQueue.poll();

            // RDT 2.1 逻辑：只有确认号等于发送的序号才算成功
            if (currentAck == tcpPack.getTcpH().getTh_seq()){
                System.out.println("ACK Success: " + currentAck);
                flag = 1; // 允许rdt_send发送下一个包
            } else {
                // 如果是 NAK (currentAck == -1) 或者错误的序号
                System.out.println("NAK or Wrong ACK. Retransmitting: " + tcpPack.getTcpH().getTh_seq());
                udt_send(tcpPack);
            }
        }
    }

    @Override
    public void recv(TCP_PACKET recvPack) {
        // 【关键修改：RDT 2.1 必须检查反馈包（ACK包）是否有位错】
        if (CheckSum.computeChkSum(recvPack) != recvPack.getTcpH().getTh_sum()) {
            System.out.println("Corrupted ACK/NAK received. Retransmitting...");
            udt_send(tcpPack); // 反馈包损坏，视同收到NAK，直接重传
            return;
        }

        System.out.println("Receive ACK Number： " + recvPack.getTcpH().getTh_ack());
        ackQueue.add(recvPack.getTcpH().getTh_ack());

        // 调用处理逻辑
        waitACK();
    }
}
```

在`recv`的开头我们增加了`if (CheckSum.computeChkSum(recvPack) != recvPack.getTcpH().getTh_sum())`,这是 RDT 2.1 区别于 2.0 的关键。在 2.1 中，**ACK 包也可能损坏**。如果发送方收到了一个损坏的反馈包，它不知道接收方到底说的是 ACK 还是 NAK，所以最安全的做法是**直接重传**当前数据包。

在`waitACK`中，只有收到的`currentACK`完全等于当前包的`seq`时才设置`flag=1`。同时我们沿用了` dataIndex * appData.length + 1`。

#### 日志

![img](https://gitee.com/HELLO-050601/hello_-picture/raw/master/{AA363607-AFE7-431B-BED0-E29F194526EE})

![img](https://gitee.com/HELLO-050601/hello_-picture/raw/master/{5AD64559-7CC8-4154-BCAF-533E3E2B3FA8})

- DATA_seq: 301 -> NO_ACK：发送方发送了序号为 301 的包，但服务器标记为 NO_ACK。
- ACK_ack: -1：接收方收到了包，但发现校验和错误（因为你手动破坏了它），于是按照逻辑回复了 NAK（-1）。
- *Re: DATA_seq: 301 -> NO_ACK：发送方收到 -1 后，触发了重传逻辑（带有 *Re: 标志），再次发送 301。
- 再次收到 ACK_ack: -1：重传的包再次被接收方判定为损坏，再次回复 NAK。

---



### RDT2.2

RDT2.2中移除NAK的讯息，在ACK中加入编号 就可以达到确认与否认的效果。

#### 接收方

```java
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
```

接收方的最大变化是：永远不发-1。如果出错了，就重复发上一次成功接收的包的序号。

#### 发送方

```java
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
    // RDT 2.2 依然要检查反馈包是否有位错
    if (CheckSum.computeChkSum(recvPack) != recvPack.getTcpH().getTh_sum()) {
        System.out.println("Corrupted ACK received. Retransmitting...");
        udt_send(tcpPack); 
        return;
    }

    // 正常的 ACK 序号入队
    ackQueue.add(recvPack.getTcpH().getTh_ack());
    waitACK();
}
```

对于发送方，我只关心收到的ACK序号是不是我刚才发的那个。只有确认号严格等于当前发送的序号才算成功，如果我收到的是之前发送的旧的ACK，就视同是NAK。

#### 日志

![QQ_1767678385993](https://gitee.com/HELLO-050601/hello_-picture/raw/master/QQ_1767678385993.png)

![QQ_1767678415709](https://gitee.com/HELLO-050601/hello_-picture/raw/master/QQ_1767678415709.png)

发送发首先发送了`Data_seq=15`，接收方回传了确认，但是这个ACK在传输过程中损坏了，所以接收方应该发送一个NACK的包。但是在RDT2.2中，我们需要把NACK换成对上一个包的ACK，即`ACK=14`，这样发送方看到后，就知道自己发送的数据包出错了，并进行重传。

​	**需要注意的是，以上的`WRONG NO_ACK`表示数据包出错，而`NO_AC`K表示返回的ACK出错。**

---



### RDT3.0

3.0不仅认为通道上可能会出错，并且还可能会丢失数据，在底层信道可能会丢失数据包或者ack包。解决丢包问题是设置倒计时器，当发送方在“适当的”时间内没有收到ack，则进行重传。

#### 发送方

```java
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
```

在这次的修改中我们并没有修改接收方，我们只是在RDT2.2的基础上引入了定时器机制。在类成员中增加了 `UDT_Timer timer` 和 `UDT_RetransTask reTrans`。`UDT_Timer`是一个独立的计时线程，用于监视传输耗时。`UDT_RetransTask reTrans`则封装了重传动作。他们能够实现非阻塞的超时监控，确保主线程在等待ACK的同时，后台存在一个计时器。在 RDT 2.2 之前的版本中，一旦发生丢包，发送方将陷入无限等待。**计时器打破了这种死锁，赋予了协议“自愈”能力。**

#### 日志

![QQ_1767432713321](https://gitee.com/HELLO-050601/hello_-picture/raw/master/QQ_1767432713321.png)

在这条记录中`DATA_seq: 5201` 发生 `DELAY` 导致 `NO_ACK`。然后发生了重传，我们计算时间差刚好为3s（稍微多了一点点），这说明我们的定时器工作正常。当包延迟或者丢失时，发送方不会死等而是在3s后自动重传。

![img](https://gitee.com/HELLO-050601/hello_-picture/raw/master/{79049931-5079-47C9-ABF7-44909FECE078})

![img](https://gitee.com/HELLO-050601/hello_-picture/raw/master/{27C7639F-47BA-43DE-9939-1B76C579DB53})

`17:27:42:039 发送 9501`，状态为 `NO_ACK`。`17:27:42:041` 接收方其实收到了并回了 `ACK_ack: 9501`，但该 ACK 状态为 **LOSS**。`17:27:45:040` 发送方超时（刚好3秒），重传 `*Re: DATA_seq: 9501`。这证明了 RDT 3.0 在**反馈信道不可靠**时的鲁棒性。发送方通过超时机制解决了 ACK 丢失带来的死锁。

---



### RDT4.0 GB+SR

首先最重要的是引入了滑动窗口的概念，前面的使用停等协议操作进行数据包的发送，一个一个包的发送会极大的拉跨数据传输的性能，于是在选择响应协议中通过滑动窗口的相关功能，通过引入使用缓存机制缓存失序到达的数据包从而应对多包传输的时序问题并更改更大的序列号seq范围实现流水线传输提高传输性能。

#### 接受方

```java
@Override
public void rdt_recv(TCP_PACKET recvPack) {
    // 校验和检测略...
    int currentSeq = recvPack.getTcpH().getTh_seq();

    if (currentSeq >= expectedSequence) {
        // 核心改动 1：失序包缓存。利用 TreeMap 自动排序特性
        if (!receiveBuffer.containsKey(currentSeq)) {
            receiveBuffer.put(currentSeq, recvPack.getTcpS().getData());
        }
        // 核心改动 2：独立确认。收到几号包就回几号包的 ACK
        sendAck(currentSeq, recvPack);

        // 核心改动 3：按序交付。检查缓存，提取连续的包滑出接收窗口
        while (receiveBuffer.containsKey(expectedSequence)) {
            dataQueue.add(receiveBuffer.remove(expectedSequence));
            expectedSequence++; // 只有补齐了断层，期待序号才增加
        }
    } else {
        // 针对已确认过的包重发 ACK，防止发送方因 ACK 丢失导致无法滑动窗口
        sendAck(currentSeq, recvPack);
    }
}
```

接收方不再盲目丢弃失序包，而是通过缓存机制实现“空间换时间”。

#### 发送方

1. 滑动窗口

```java
private int base = 1;           // 窗口基序号
private int nextSeqNum = 1;     // 下一个待发送序号
private int windowSize = 8;     // 窗口大小 N

// 发送前检查窗口是否满（流量控制）
while (nextSeqNum >= base + windowSize) {
    // 忙等待（窗口满）
}
```

使用 `base` 和 `nextSeqNum` 动态维护发送窗口 `[base, base + windowSize - 1]`，支持连续发送多个未确认分组，突破 RDT 3.0 停等限制。下面的while循环则可以保证未确认分组的数量不超过窗口数量。

```java
private List<TCP_PACKET> senderBuffer = new ArrayList<>();
senderBuffer.add(packet);
```

缓存窗口内所有已发送但未确认的分组，为超时后重传整个窗口提供数据基础，是 GBN 区别于停等协议的关键。

```java
if (base == nextSeqNum) {
    startGBNTimer();
}
// ...
TCP_PACKET[] packets = senderBuffer.toArray(new TCP_PACKET[0]);
reTrans = new TaskPacketsRetrans(client, packets);
timer.schedule(reTrans, 3000, 3000);
```

仅对窗口首包（`base`）设一个计时器；超时时重传 `senderBuffer` 中全部分组，体现 GBN “回退 N” 的核心行为



```java
@Override
public void rdt_send(int dataIndex, int[] appData) {
    // 窗口满则等待（GBN 流量控制）
    while (nextSeqNum >= base + windowSize) { }

    // 封装分组（略：校验和等属旧版机制）
    tcpH.setTh_seq(nextSeqNum); 
    TCP_PACKET packet = new TCP_PACKET(tcpH, tcpS, destinAddr);
    senderBuffer.add(packet);
    udt_send(packet);

    // 若是窗口首包，启动计时器（GBN 单计时器）
    if (base == nextSeqNum) {
        startGBNTimer();
    }

    nextSeqNum++; 
}
```

这里我们实现了GBN的三个新特性：1. 窗口满则等待 2. 无停等连续发送 3.仅对于`base`启动计时器。

缓存加入和序号递增是窗口机制的基础支持。

```java
@Override
public void recv(TCP_PACKET recvPack) {
    if (CheckSum.computeChkSum(recvPack) != recvPack.getTcpH().getTh_sum()) 
        return; // 校验和属旧机制，此处仅过滤

    int currentAck = recvPack.getTcpH().getTh_ack();
    if (currentAck >= base) {
        // 累积确认：移除已确认分组
        int ackCount = currentAck - base + 1;
        for (int i = 0; i < ackCount; i++) {
            if (!senderBuffer.isEmpty()) senderBuffer.remove(0);
        }
        base = currentAck + 1; // 滑动窗口

        // 动态管理计时器
        if (base == nextSeqNum) {
            timer.cancel(); // 全部确认，停表
        } else {
            startGBNTimer(); // 重启计时器监控新 base
        }
    }
}
```

这是 GBN 接收反馈的核心。**利用 ACK 的累积语义批量推进窗口，并通过单计时器重置维持对最早未确认包的监控，完全区别于 RDT 3.0 的单包确认模式。**

```java
private void startGBNTimer() {
    if (timer != null) timer.cancel();
    timer = new UDT_Timer();
    TCP_PACKET[] packets = senderBuffer.toArray(new TCP_PACKET[0]);
    reTrans = new TaskPacketsRetrans(client, packets);
    timer.schedule(reTrans, 3000, 3000);
}
```

超时时重传 整个发送缓存（即当前窗口内所有未确认包）。

```java
@Override
public void waitACK() {
    synchronized (lock) {
        if(!ackQueue.isEmpty()){
            int currentAck = (Integer)ackQueue.poll();
            
            // 核心改动：计算 ACK 包在当前窗口中的相对位置
            int index = currentAck - base; 
            if (index >= 0 && index < ackedStatus.size()) {
                // 1. 独立确认：仅标记该包已收到，不影响其他包
                ackedStatus.set(index, true); 
                
                // 2. 条件滑动：只有 base 指向的包已确认，窗口才连续滑动
                while (!ackedStatus.isEmpty() && ackedStatus.get(0)) {
                    ackedStatus.remove(0);   // 移除确认状态标记
                    senderBuffer.remove(0);  // 移除发送缓存中的包
                    base++;                  // 推进窗口基序号
                    
                    // 拥塞控制：随滑动动态增加 cwnd
                    if (cwnd < ssthresh) cwnd += 1.0;
                    else cwnd += 1.0 / (int)cwnd;
                }
                
                // 3. 计时器管理：如果窗口内还有未确认包，则为新的 base 重启计时
                if (base == nextSeqNum) {
                    if (timer != null) timer.cancel();
                } else {
                    startSRTimer(); 
                }
            }
        }
    }
}
```

**SR 放弃了累积确认语义，改为独立确认标记。** 只有当窗口最左端的包（`base`）被确认时，窗口才向右滑动。

```java
private void startSRTimer() {
    if (timer != null) timer.cancel();
    timer = new UDT_Timer();
    
    reTrans = new TimerTask() {
        @Override
        public void run() {
            synchronized (lock) {
                if (!senderBuffer.isEmpty()) {
                    // 核心改动：不再重传整个 buffer，仅重传窗口内最早未确认的包
                    udt_send(senderBuffer.get(0)); 
                    
                    // 触发拥塞控制：超时回退
                    ssthresh = Math.max(cwnd / 2.0, 2.0);
                    cwnd = 1.0;
                }
            }
        }
    };
    timer.schedule(reTrans, 3000, 3000);
}
```

同时避免了 GBN 的“回退 N 步”浪费，超时时仅补传丢失的那一个分组。

#### 新建批量重传类 `TaskPacketsRetrans`

```java
package com.ouc.tcp.test;

import java.util.TimerTask;
import com.ouc.tcp.client.Client;
import com.ouc.tcp.message.TCP_PACKET;

/**
 * GBN重传任务类
 * 继承自 TimerTask，用于在计时器超时时执行批量重传
 */
public class TaskPacketsRetrans extends TimerTask {
    private Client senderClient;
    private TCP_PACKET[] packets;

    /* 构造函数：传入客户端引用和需要重传的所有数据包数组 */
    public TaskPacketsRetrans(Client client, TCP_PACKET[] packets4Retrans) {
        super();
        this.senderClient = client;
        this.packets = packets4Retrans;
    }

    @Override
    /* 核心逻辑：超时后，循环发送数组中的每一个包 */
    public void run() {
        if (packets != null && packets.length > 0) {
            for (int i = 0; i < packets.length; i++) {
                // 调用底层的发送接口重传每一个包
                senderClient.send(packets[i]);
            }
        }
    }
}
```

该类通过构造函数接收一个 `Client` 对象和一个 `TCP_PACKET[]` 数组。在方法内部使用 for 循环遍历整个数据包数组，并逐个调用 `senderClient.send(packet)`。它将多个待重传的包打包成一个原子任务，当计时器超时信号触发时，能瞬间完成“回退 N 步”的动作，确保接收方能重新按序接收缺失的分组。

#### 日志

![QQ_1767438300109](https://gitee.com/HELLO-050601/hello_-picture/raw/master/QQ_1767438300109.png)

从 1 到 8 号包的发出时间非常密集（约 100ms 内全部发出）。发送方在没有收到 ACK 1 的回复之前，就已经把 DATA_seq: 2 到 8 全部压入信道了。这证明了协议不再是 RDT 3.0 的“停止-等待”，而是允许窗口内多个分组并行传输。

![QQ_1767438405119](https://gitee.com/HELLO-050601/hello_-picture/raw/master/QQ_1767438405119.png)

![QQ_1767438434395](https://gitee.com/HELLO-050601/hello_-picture/raw/master/QQ_1767438434395.png)

当 seq: 96 丢失后，接收方收到了完好的 97-102 号包。接收方并没有接收它们，而是**重复发送 ACK 95**（上一个正确包的确认）。这证明了 GBN 接收方的逻辑——**只按序接收，丢弃所有失序分组**。

![QQ_1767438517186](https://gitee.com/HELLO-050601/hello_-picture/raw/master/QQ_1767438517186.png)

当 96 号包超时重传后，发送方并不是只重传 96。观察时间戳 18:47:02:329：在同一毫秒内，发送方把之前“在途”但没被确认的 **97, 98, 99, 100, 101, 102, 103** 全部重传了一遍。

![QQ_1767683837592](https://gitee.com/HELLO-050601/hello_-picture/raw/master/QQ_1767683837592.png)

![QQ_1767682960591](https://gitee.com/HELLO-050601/hello_-picture/raw/master/QQ_1767682960591.png)

- `14:40:13:387 DATA_seq: 12  NO_ACK` —— **序号 12 丢失** 。
- `14:40:13:402 DATA_seq: 13  ACKed` —— **序号 13 被正常接收并 ACK** 。
- `14:40:13:416 DATA_seq: 14  ACKed` —— **序号 14 被正常接收并 ACK** 。

这体现了 SR 的**独立确认机制**。即使 `seq 12` 没到，接收方依然缓存了 `13` 和 `14`，并分别回传了它们的 ACK。如果是 GBN，这里 `13` 和 `14` 都会显示为对 `11` 的重复确认。

- `14:40:16:576 *Re: DATA_seq: 12  ACKed` —— **只重传了 seq 12** 。
- `14:40:16:578 DATA_seq: 24  ACKed` —— **紧接着就开始发送全新的 seq 24** 。

注意看时间戳。在 16:576 重传完 `12` 后，发送方并没有重传 `13` 到 `23`（因为它们已经在之前被 ACK 了 ），而是直接发送新数据。这正是 SR **“精准补传”** 的体现

---



### RDT5.0:Tahoe

Tahoe版本中需要完成的任务是慢开始、拥塞控制、快重传，在发送方需要设置拥塞窗口cwnd以及门限值，Tahoe版本采用的是累计确认，不是接收到一个数据包就立即发回对该数据包的确认，而是返回前面已经按序到达的所有数据包中最后一个数据包的确认。

首先得话收方（Receiver）完全不需要修改（因为 GBN 的累积确认逻辑与 Tahoe 兼容），我们只对发送方（Sender）进行逻辑增强。

#### 发送方

```java
// --- Tahoe 新增变量 ---
private double cwnd = 1.0;      // 拥塞窗口
private double ssthresh = 16.0; // 慢开始门限

@Override
public void rdt_send(int dataIndex, int[] appData) {
    // 使用 cwnd 替代固定 windowSize 控制发送速率
    while (true) {
        synchronized (lock) {
            if (nextSeqNum < base + (int)cwnd) break; // 动态窗口限制
        }
        try { Thread.sleep(5); } catch (InterruptedException e) {}
    }
    // ...（封装发送）
}
```

发送方不再受`windowSize`的控制而是由拥塞窗口`cwnd`动态来决定，初始 `cwnd=1`，随网络反馈增长，体现 **“探测可用带宽”** 的拥塞控制思想。

```java
reTrans = new TaskPacketsRetrans(client, packets) {
    @Override
    public void run() {
        synchronized (lock) {
            System.out.println("!!! Timeout Detected. Reseting cwnd to 1.");
            ssthresh = Math.max(cwnd / 2, 2.0); // 门限设为当前 cwnd 一半
            cwnd = 1.0;                         // 回到慢开始
            dupACKCount = 0;
        }
        super.run(); // 执行重传
    }
};
```

超时被视为**严重拥塞信号**。Tahoe 在此执行：
 （1）`ssthresh = cwnd / 2`；（2）`cwnd = 1`；（3）重新进入**慢开始阶段**。
 这是 Tahoe 区别于 Reno 的关键——**无快恢复，直接回退到最保守状态**。

```java
@Override
public void waitACK() {
    synchronized (lock) {
        if (!ackQueue.isEmpty()) {
            int currentAck = ackQueue.poll();

            if (currentAck >= base) {
                // --- 新 ACK：窗口增长 ---
                if (cwnd < ssthresh) {
                    cwnd += 1.0;           // 慢开始：每 ACK 增 1
                } else {
                    cwnd += 1.0 / (int)cwnd; // 拥塞避免：每 RTT 增 1
                }
                // ...（滑动窗口逻辑）

                lastACK = currentAck;
                dupACKCount = 0;

            } else if (currentAck == lastACK) {
                // --- 冗余 ACK：快重传判断 ---
                dupACKCount++;
                if (dupACKCount == 3) {
                    System.out.println("!!! 3 Dup ACKs. Fast Retransmit.");
                    ssthresh = Math.max(cwnd / 2, 2.0);
                    cwnd = 1.0; // Tahoe：快重传后仍回到慢开始！

                    if (timer != null) timer.cancel();
                    startGBNTimer(); // 立即重传
                }
            }
        }
    }
}
```

- **新 ACK 到达** → 根据 `cwnd` 与 `ssthresh` 关系，执行**慢开始**（指数增长）或**拥塞避免**（线性增长）；
- **连续 3 个冗余 ACK** → 触发 **快重传**，立即重传丢失包；
- **关键 Tahoe 特征**：即使快重传，也**将 `cwnd` 重置为 1**（而 Reno 会进入快恢复）。
  这体现了 Tahoe 对拥塞的**极度保守策略**。

#### 日志

![QQ_1767440827978](https://gitee.com/HELLO-050601/hello_-picture/raw/master/QQ_1767440827978.png)

我们连续发送超过3个相同的ACK后发送方立即重传（在日志中，这段时间间隔小于我们设定的3s）。这说明我们实现了快重传。

![QQ_1767442192630](https://gitee.com/HELLO-050601/hello_-picture/raw/master/QQ_1767442192630.png)

我们在最后（当然前面也肯定是有的）因为1000的包没有收到所以连着发了4个1000的ACK_ack.

![QQ_1767604342755](https://gitee.com/HELLO-050601/hello_-picture/raw/master/QQ_1767604342755.png)

我们现在根据这个可视化的图片（忽略这个标题）来分析一下。

1. **初始慢开始阶段**
   - 从 `cwnd = 1` 开始，每收到一个 ACK，`cwnd += 1`；
   - 曲线呈**指数增长**（阶梯状上升）；
   - 直到 `cwnd` 达到 `ssthresh = 16`

2. **进入拥塞避免阶段**

   * 当 `cwnd >= ssthresh` 后，进入拥塞避免；

   * 此时 `cwnd` 增长变缓，变为**线性增长**（每 RTT 增加 `1/cwnd`）；
   * 曲线平滑上升，斜率逐渐减小。

3. **首次超时事件**

   * `cwnd` 突然下降至 1；
   * `ssthresh` 更新为当前 `cwnd` 的一半（≈8）；
   * 重新进入**慢开始**阶段

---



### RDT5.1 (Reno)

收到 3 个冗余 ACK 时，认为网络虽然丢包了但还能传数据，所以执行 **快恢复 (Fast Recovery)**：将 `cwnd` 减半而不是降到 1，并跳过慢开始，直接进入拥塞避免阶段。

#### 发送方

```java
if (dupACKCount == 3) {
    ssthresh = Math.max(cwnd / 2.0, 2.0);
    cwnd = ssthresh + 3.0; // ← 关键改进：不设为 1！
    udt_send(senderBuffer.get(0)); // 快重传
}
```

Tahoe 在此会执行 `cwnd = 1` 并重启慢开始；
 Reno 则将 `cwnd` 设为 `ssthresh + 3`，**避免管道排空**，保持数据流连续。

```java
else if (dupACKCount > 3) {
    cwnd += 1.0; // 每多一个冗余 ACK，窗口临时 +1
}
```

在等待丢失包确认期间，每收到一个额外冗余 ACK，就允许多发一个新包，**维持网络利用率**。

2. 增加“快恢复”期间的窗口膨胀

```java
在等待丢失包确认期间，每收到一个额外冗余 ACK，就允许多发一个新包，维持网络利用率。
```

旦收到新 ACK（表明丢失包已成功接收），立即退出快恢复，**平稳过渡到拥塞避免阶段**，避免震荡。

**Reno 相比 Tahoe 的唯一核心改进是引入“快恢复”机制：在检测到丢包时（3 冗余 ACK），不将拥塞窗口重置为 1，而是通过 `cwnd = ssthresh + 3` 维持传输速率，并在后续 ACK 中平滑恢复，显著提升吞吐效率。**

#### 日志

![QQ_1767614035088](https://gitee.com/HELLO-050601/hello_-picture/raw/master/QQ_1767614035088.png)

1. 慢开始阶段 

- 初始行为：起始 `cwnd = 1`。
- 增长方式：每收到一个 ACK，`cwnd` 增加 1。在按“传输轮次”展示的图中，这表现为明显的指数规律增长。
- 门限触发：当 `cwnd` 达到初始 `ssthresh = 16` 时，停止指数增长，进入拥塞避免阶段。

2. 拥塞避免阶段 

- 行为：此时 `cwnd >= ssthresh`。
- 增长方式：`cwnd` 增长变得平缓，每个轮次大约只增加 1，呈现出线性增长的特征（加法增大）。这反映了协议在接近网络容量时的“保守增长”策略，以探测带宽上限。

3. Reno 的核心改进：快恢复

​		图中绿色三角形标记所展示的关键逻辑，也是 Reno 区别于 Tahoe 的地方：

- 触发条件：发送方连续收到 3 个冗余 ACK。这通常意味着网络只是发生了轻微丢包，而不是严重的持续拥塞。
- 对比分析：
  - Tahoe 的做法：一旦丢包（无论原因），直接将 `cwnd` 重置为 1，重新进入慢开始。这会导致传输速率剧烈抖动。
  - Reno 的改进（快恢复）：
    1. 乘法减小：将 `ssthresh` 设置为当前 `cwnd` 的一半。
    2. 跳过慢开始：将 `cwnd` 直接设置为新的 `ssthresh + 3`（图中绿色三角形的高点），并立即进入拥塞避免。
- 直观表现：在你的图中，你会看到 `cwnd` 在遇到丢包时并没有“掉到底部”，而是像“锯齿”一样仅跌落一半左右，然后迅速恢复增长。这极大地提高了链路的利用率。

4. 超时事件响应 (× 标记)

- 行为：图中黑色的 `×` 标记表示发生了 超时
- 逻辑：即便在 Reno 中，如果发生了超时（说明网络可能发生了严重的堵塞或中断），协议依然会采取最保守的策略：
  1. `ssthresh` 减半。
  2. `cwnd` 强行重置为 1（如图中 `×` 处所示）。
- 结论：通过图中“锯齿状跌落”（快恢复）和“断崖式跌落”（超时）的对比，完美体现了 Reno 区分对待不同程度网络异常的能力。

---



## 总结

### 未完全完成的项目，说明完成中遇到的关键困难，以及可能的解决方式。

 RDT2.1 RDT2.2

 RDT3.0

RDT4.0 流水线协议  RDT4.1 Go-Back-N  RDT4.2 SR  

RDT5.0 Tahoe RDT5.1 Reno 所有版本均已完成

1. 关于日志的可视化问题。

在这次的开发中，在前期可能还好但是在后期，特别是Reno和Tahoe两个版本，我们要实现慢开始、快恢复、拥塞控制等等功能，但是仅仅观察我们的日志是很费事费时的而且不够直观。所以我想要做一个可视化的脚本和记录函数来帮助我们，但是可能是模拟的局限性或者是其他的原因导致我们快恢复这个功能总是不够直观。

### 实验过程中采用迭代开发的优点或问题

1. 迭代开发的优点：
   1. 降低问题的复杂性：TCP协议逻辑极其复杂。我们如果从0开始就实现Reno，由于同时存在位错、丢包、乱序还有拥塞控制等问题，一旦出现问题，我们很难定位到是哪个模块的问题。然后通过迭代，将我们的大问题变成一个一个的小问题，在不同的版本中实现，降低了我们问题的复杂性；
   2. 验证逻辑的连续性：在这次实验中我们的每一个版本都是在上一个版本的基础上实现的，这样提高了我们逻辑的连续性，提高了我们的开发效率并且保证了我们核心功能的稳定性。
   3. 便于性能的对比：通过迭代，我们可以清楚地观察到性能的阶梯式提升。
2. 遇到的问题：
   1. 重构成本：随着我们迭代的深入，我们最开始的代码可能会限制我们新特性的加入；
   2. 回归测试的压力：在引入新的功能的时候，很容易就破坏了原有的可靠的传输逻辑；
   3. 状态机的维护难度：伴随着我们RDT版本的不断更迭，发送方和接收方的状态变得越来越多了。我们在手动实现这些状态转换时，判断变得越来越多，越来越冗长。

### 实验中遇到的问题

**问题①：重传报文序号覆盖问题。**

- **描述**：在 GBN 阶段，日志显示重传的一组包序号全部相同（例如全是 8）。
- **解决办法**：在 `rdt_send` 打包时，停止复用成员变量 tcpH 和 tcpS，改为显式执行 `new TCP_HEADER()` 和 `new TCP_SEGMENT()`。确保 `senderBuffer` 中存储的是每个分组独立的内存实例。

**问题②：计时器不可复用导致系统崩溃。**

- **描述**：重启计时器时抛出 IllegalStateException: Timer already cancelled。
- **解决办法**：Java 的 Timer 调用 cancel() 后不可再次调度。重构 startGBNTimer 方法，在每次需要重新计时前先取消旧计时器，随后立即实例化一个新的 UDT_Timer 对象。

**问题③：多线程竞态条件导致的卡死。**

- **描述**：在 eFlag=7 丢包测试下，发送方缓存 ArrayList 经常出现序号空洞，导致两端永远失联。
- **解决办法**：引入 synchronized (lock) 同步锁保护 senderBuffer 及其指针，确保 rdt_send（写）与 recv（读/删）线程的操作具有原子性。同时在忙等待中加入 Thread.sleep(5) 释放 CPU 资源，防止接收线程发生线程饥饿。

**问题④：快重传逻辑的“延迟”执行。**

- **描述**：检测到 3 个冗余 ACK 后，重传动作依然在 3 秒后才发生。
- **解决办法**：原本逻辑仅是重置了计时器。修正方案是在满足 `dupACKCount == 3` 的判定分支中，直接显式调用一次 `udt_send(senderBuffer.get(0))`，确保重传动作即时发生，真正落实“快”重传。

**问题⑤：开发环境的版本兼容性障碍。**

- **描述**：实验库文件基于 Java 6，在现代 IDE（Java 9+）中存在接口变动导致无法运行。
- **解决办法**：采用 Java 8 作为底层环境，并强制设置编译器级别为 Java 6。Java 8 能够完美向上兼容 Java 6 的字节码，同时避免了高版本（如 Java 23）对旧接口的大幅重构问题。

### 对于实验系统提出问题或建议

1. 讲解ppt的状态图

![QQ_1767613272095](https://gitee.com/HELLO-050601/hello_-picture/raw/master/QQ_1767613272095.png)

我觉得这些状态图实际上来说可以多一些注释这类的，单纯的只是看图片真的很难懂，可以加注解，然后在下面配文字说明的。

2. 实验所需的环境

* 还是使用的Java6，学校老师真的不打算改一下吗？eclipse和idea比较新的版本都不支持这个了，不能够说使用比较新的Java版本把实验代码给重写一下吗？
* 关于这个网络环境模拟：代码中的`eflag`是什么意思？这个在代码和ppt中都没有说清楚（不排除我没找到）。最后我是在学长的圣遗物中找到的，如下：

![img](https://gitee.com/HELLO-050601/hello_-picture/raw/master/{F1627499-F262-4053-AB80-C11223140546})

3. 这个日志难道不能采用可视化的吗？用csv或者其他的形式，最后做成折线图之类的？