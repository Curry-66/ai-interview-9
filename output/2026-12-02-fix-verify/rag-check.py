"""验证 RAG 知识库引用：跑一场真实面试，检查报告的 kbRefs / plan.kbRef 是否落在引用池内。"""
import json
import time
import urllib.request
import urllib.error

BASE = "http://localhost:8081/api/v1"
VALID = set()   # main() 里从后端查（不同岗位的编号段不同）


def call(method, path, token=None, body=None, timeout=240):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            raw = r.read().decode()
            return r.status, (json.loads(raw) if raw else None)
    except urllib.error.HTTPError as e:
        raw = e.read().decode()
        return e.code, (json.loads(raw) if raw else None)


def pool_of(position_id):
    """合法引用池必须从后端查，不能硬编码：种子数据里岗位 1 用的是 KB-001~005 + KB-011~016"""
    st, tk = call("POST", "/auth/login", body={
        "email": "admin@interview.local", "password": "admin123"})
    rows = call("GET", "/admin/knowledge-items?page=1&size=200", tk["token"])[1]
    return {r["kbCode"] for r in rows if r.get("positionId") == position_id}


# 刻意写得「有料」：覆盖索引/执行计划/缓存/Redis/权衡，方便模型在知识库里找到对应条目
DEEP_ANSWERS = {
    1: "接口幂等我用唯一索引兜底：建一张去重表，把业务侧生成的 requestId 做唯一键，插入冲突就返回已有结果；"
       "这比依赖 Redis 更可靠，因为不担心锁服务挂了。索引上我给这台表建了唯一索引，插入用的是 INSERT IGNORE，"
       "冲突时不抛异常直接拿历史行。高并发下前面再加一层 Redis setnx 做前置拦截，把重复请求挡在数据库外面。",
    2: "分库分表我按用户 ID 取模切，均匀但跨分片聚合麻烦。所以我又建了映射表，把常用的查询维度映射到分片键；"
       "分页用二次查询法，先在各分片查主键再回查。慢查询排查我会先看监控定位是 DB 还是 GC，"
       "再拉慢查询日志，用 EXPLAIN 看 type 和 rows，重点检查索引失效——隐式类型转换、函数作用于索引列、最左前缀被破坏这几种。",
    3: "优惠券发放我先用 Redis 的 Lua 脚本做原子扣减，库存和用户领取记录都放 Redis，脚本里先查用户是否已领再扣库存，"
       "两个判断和扣减在一个原子操作里完成。异步落库用消息队列削峰，DB 侧再用唯一索引做最后一道防线防重复领取。"
       "缓存击穿我加了互斥锁重建，雪崩则给过期时间加随机抖动。",
    4: "和同事分歧时我先明确分歧点：是技术判断不同还是对业务优先级理解不同。然后不争论，用小实验或压测数据验证，"
       "必要时做技术 spike 出一份数据再开会。最后以业务优先级决策，即使不采纳也把结论和依据记录下来。",
    5: "一年内先把 MySQL 索引与执行计划、Redis 缓存这层的基础打透，每半年做一次压测复盘；"
       "两到三年往系统设计走，把分布式事务、缓存一致性这些场景摸透，目标是能独立负责一个高并发模块的容量规划。",
}


def main():
    global VALID
    VALID = pool_of(1)
    email = "rag%d@tmp.local" % int(time.time())
    st, reg = call("POST", "/auth/register", body={
        "email": email, "password": "test12345", "displayName": "RAG 验证"})
    assert st == 200, reg
    token = reg["token"]

    st, s = call("POST", "/sessions", token, {"positionId": 1})
    sid = s["id"]
    print("会话 %s，岗位 %s，%d 题" % (sid, s["positionName"], len(s["questionItems"])))

    for step in range(20):
        st, d = call("GET", "/sessions/%d" % sid, token)
        if d.get("status") != "IN_PROGRESS":
            break
        target = next((i for i in d["questionItems"] if i["rounds"][-1]["role"] == "INTERVIEWER"), None)
        if target is None:
            break
        seq = target["rounds"][-1]["seq"]
        idx = target["questionIndex"]
        body = DEEP_ANSWERS.get(idx, "补充一下这个点的边界条件。") if seq == 0 else \
            "再补充：这个方案我实际压测过，瓶颈在锁竞争，所以我又加了一层本地缓存前置，并把过期时间加了随机抖动。"
        st, r = call("POST", "/sessions/%d/answers" % sid, token, {
            "questionItemId": target["id"], "content": body,
            "answerToken": "rag-%d-%d-%d" % (sid, idx, seq), "clientVersion": d["version"]})
        if st not in (200, 201):
            print("提交失败", r)
            break
        print("  Q%d seq=%d -> %s" % (idx, seq, st))

    st, rep = call("POST", "/sessions/%d/report" % sid, token)
    p = (rep or {}).get("payload") or {}
    print("\n报告状态 =", (rep or {}).get("status"), " 总分 =", p.get("totalScore"))

    print("\n内容四维的 kbRefs：")
    cited = []
    for k, v in (p.get("contentScores") or {}).items():
        refs = v.get("kbRefs") or []
        cited += refs
        print("  %-12s score=%s kbRefs=%s" % (k, v.get("score"), refs))

    print("\n练习计划的 kbRef：")
    for item in p.get("plan") or []:
        print("  %s -> kbRef=%r" % (item.get("topic"), item.get("kbRef")))
        if item.get("kbRef"):
            cited.append(item["kbRef"])

    bad = [c for c in cited if c not in VALID]
    print("\n岗位 %d 的合法引用池 = %s" % (1, sorted(VALID)))
    print("引用总数 = %d，全部 = %s" % (len(cited), sorted(set(cited))))
    print("越界/编造编号 =", bad if bad else "无")
    return 0 if cited and not bad else 1


if __name__ == "__main__":
    raise SystemExit(main())
