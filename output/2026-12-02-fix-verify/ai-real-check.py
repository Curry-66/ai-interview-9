"""真实 DeepSeek 链路端到端自检：出题 → 多轮作答/追问 → 定稿 → 生成报告 → 成长曲线。"""
import json
import time
import urllib.request
import urllib.error

BASE = "http://localhost:8081/api/v1"


def call(method, path, token=None, body=None, timeout=240):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    t0 = time.time()
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            raw = r.read().decode()
            return r.status, (json.loads(raw) if raw else None), round(time.time() - t0, 1)
    except urllib.error.HTTPError as e:
        raw = e.read().decode()
        return e.code, (json.loads(raw) if raw else None), round(time.time() - t0, 1)


ANSWERS = [
    "MySQL 可重复读下间隙锁锁的是索引记录之间的空隙，目的是阻止其它事务在这个间隙里插入新行，"
    "从而避免幻读。它会出现的场景是范围查询加锁时，比如 select ... where id between 10 and 20 for update，"
    "锁住的不只是 10 到 20 这些行，还有中间的空隙。边界情况是唯一索引等值命中时间隙锁会退化成记录锁，"
    "所以并不是所有查询都会加间隙锁。",
    "线程池核心参数我先定队列容量再定线程数。如果任务是 CPU 密集，线程数取核数加一；IO 密集可以放大到核数乘二。"
    "队列我一般用有界队列，无界队列在流量突增时会直接把内存打满。拒绝策略我选 CallerRuns，"
    "让调用方线程自己跑，起到反压作用，比直接丢弃更可控。",
    "索引失效最常见的是对索引列做函数运算或者隐式类型转换，比如字符串列用数字去比较。"
    "另外前导模糊 like '%abc' 也会让索引失效，因为它没法用最左前缀。"
    "排查我一般先 explain 看 type 是不是 ALL，再看 key 是不是 null，最后看 rows 估算值。",
    "分布式事务我优先考虑最终一致，用本地消息表加定时补偿，而不是强一致的二阶段提交。"
    "因为 2PC 在协调者宕机时会阻塞参与者，可用性太差。"
    "对账是兜底手段，每天跑一次差异对比，把不一致的单据推到人工工单。",
    "系统设计题我先定边界。假设日活一百万，读多写少，读写比大概十比一。"
    "存储层先按用户 ID 分库分表，缓存层用 Redis 挡热点，"
    "最后埋点监控 P99 和错误率，出事能快速定位到具体分片。",
]


def main():
    email = "e2e%d@tmp.local" % int(time.time())
    st, reg, _ = call("POST", "/auth/register", body={
        "email": email, "password": "test12345", "displayName": "端到端验证"})
    assert st == 200, reg
    token = reg["token"]
    print("注册:", email)

    st, s, dt = call("POST", "/sessions", token, {"positionId": 1})
    print("\n[1] 创建会话 status=%s 耗时=%ss 题数=%d" % (st, dt, len(s["questionItems"])))
    sid = s["id"]
    for it in s["questionItems"]:
        print("    Q%d %s | %s" % (
            it["questionIndex"], it["difficulty"],
            it["rounds"][0]["content"][:58].replace("\n", " ")))

    seq = 0
    follow_ups = 0
    for step in range(24):
        st, d, _ = call("GET", "/sessions/%d" % sid, token)
        if d.get("status") != "IN_PROGRESS":
            print("\n    会话已转 %s" % d.get("status"))
            break
        ver = d["version"]
        # 需要作答的题：最后一轮是面试官发问
        target = next((i for i in d["questionItems"] if i["rounds"][-1]["role"] == "INTERVIEWER"), None)
        if target is None:
            print("\n    所有题目已闭环")
            break
        seq += 1
        body = {
            "questionItemId": target["id"],
            "content": ANSWERS[target["questionIndex"] - 1] if target["rounds"][-1]["seq"] == 0
            else "补充一下：这个方案我实测过，压测下 P99 在 40ms 左右，主要瓶颈在锁竞争；"
                 "如果并发再翻一倍，我会把热点 key 做本地缓存前置，或者按 key 哈希再拆一层。",
            "answerToken": "e2e-%d-%d" % (sid, seq),
            "clientVersion": ver,
        }
        st, r, dt = call("POST", "/sessions/%d/answers" % sid, token, body)
        if st not in (200, 201):
            print("    提交失败:", r)
            break
        tag = "追问" if target["rounds"][-1]["seq"] > 0 else "主问"
        print("    %s Q%d seq=%d -> %s 耗时=%ss 状态=%s%s" % (
            tag, target["questionIndex"], target["rounds"][-1]["seq"], st, dt,
            r.get("followUpState"),
            "" if not r.get("followUpContent") else
            " | 追问: " + r["followUpContent"][:56].replace("\n", " ")))
        if r.get("followUpContent"):
            follow_ups += 1

    st, f, dt = call("POST", "/sessions/%d/finish" % sid, token)
    print("\n[2] 结束会话 status=%s 耗时=%ss -> %s" % (st, dt, f.get("status")))

    st, rep, dt = call("POST", "/sessions/%d/report" % sid, token)
    print("[3] 生成报告 status=%s 耗时=%ss 报告状态=%s" % (st, dt, (rep or {}).get("status")))
    p = (rep or {}).get("payload") or {}
    print("    总分=%s 计分题数=%s" % (p.get("totalScore"), p.get("answeredCount")))
    dims = p.get("dimensions") or {}
    if dims:
        print("    四维:", {k: (v.get("score") if isinstance(v, dict) else v) for k, v in dims.items()})
    pq = p.get("perQuestion") or []
    print("    逐题点评 %d 条" % len(pq))
    for x in pq[:5]:
        print("      Q%s score=%s | %s" % (
            x.get("questionIndex"), x.get("score"), (x.get("comment") or "")[:52].replace("\n", " ")))
    print("    亮点:", str(p.get("highlights"))[:110])
    print("    建议:", str(p.get("suggestions"))[:110])

    st, g, _ = call("GET", "/me/growth", token)
    print("\n[4] 成长曲线 status=%s 分线=%d" % (st, len(g) if isinstance(g, list) else -1))
    if isinstance(g, list) and g:
        for line in g:
            print("    %s -> %d 个点" % (line.get("positionName"), len(line.get("points") or [])))
    print("\n追问总数 =", follow_ups)
    return sid


if __name__ == "__main__":
    main()
