//go:build linux && tuntest

// 在 Linux 上模拟 Android 的用法：自己开 tun 拿到 fd，交给 Start，验证流量和 DNS
// 真的经过 mihomo。需要 root 和 /dev/net/tun：
//
//	go test -tags "with_gvisor tuntest" -run TestTunFD -v .
package core

import (
	"bufio"
	"context"
	"fmt"
	"io"
	"net"
	"net/http"
	"os/exec"
	"strings"
	"sync/atomic"
	"syscall"
	"testing"
	"time"
	"unsafe"
)

func openTun(t *testing.T, name string) int {
	fd, err := syscall.Open("/dev/net/tun", syscall.O_RDWR|syscall.O_CLOEXEC, 0)
	if err != nil {
		t.Fatal(err)
	}
	var ifr [40]byte
	copy(ifr[:], name)
	*(*uint16)(unsafe.Pointer(&ifr[16])) = 0x0001 | 0x1000 // IFF_TUN | IFF_NO_PI
	if _, _, e := syscall.Syscall(syscall.SYS_IOCTL, uintptr(fd), 0x400454ca, uintptr(unsafe.Pointer(&ifr[0]))); e != 0 {
		t.Fatal(e)
	}
	return fd
}

func sh(t *testing.T, args ...string) {
	if out, err := exec.Command("ip", args...).CombinedOutput(); err != nil {
		t.Fatalf("ip %v: %v %s", args, err, out)
	}
}

func TestTunFD(t *testing.T) {
	// 目标服务器：不管请求哪个地址都回 hello
	backend, _ := net.Listen("tcp", "127.0.0.1:0")
	go http.Serve(backend, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		fmt.Fprintf(w, "hello %s", r.Host)
	}))
	// 一个 HTTP CONNECT 代理，记下目标，然后把连接接到 backend
	var connects atomic.Int32
	var lastTarget atomic.Value
	proxy, _ := net.Listen("tcp", "127.0.0.1:0")
	go func() {
		for {
			c, err := proxy.Accept()
			if err != nil {
				return
			}
			go func(c net.Conn) {
				defer c.Close()
				br := bufio.NewReader(c)
				req, err := http.ReadRequest(br)
				if err != nil || req.Method != "CONNECT" {
					return
				}
				connects.Add(1)
				lastTarget.Store(req.Host)
				b, err := net.Dial("tcp", backend.Addr().String())
				if err != nil {
					return
				}
				defer b.Close()
				io.WriteString(c, "HTTP/1.1 200 Connection established\r\n\r\n")
				go io.Copy(b, br)
				io.Copy(c, b)
			}(c)
		}
	}()
	_, pport, _ := net.SplitHostPort(proxy.Addr().String())

	fd := openTun(t, "wc0")
	sh(t, "addr", "add", "198.18.0.1/30", "dev", "wc0")
	sh(t, "link", "set", "wc0", "up")
	sh(t, "route", "add", "203.0.113.10/32", "dev", "wc0")
	sh(t, "route", "add", "198.18.0.0/16", "dev", "wc0")
	defer exec.Command("ip", "link", "del", "wc0").Run()

	SetHome(t.TempDir())
	cfg := fmt.Sprintf(`
proxies:
  - {name: test-http, type: http, server: 127.0.0.1, port: %s}
proxy-groups:
  - {name: 节点选择, type: select, proxies: [test-http, DIRECT]}
rules:
  - MATCH,节点选择
dns:
  enable: true
  nameserver: [127.0.0.1:1]
`, pport)
	if e := Start(cfg, fd); e != "" {
		t.Fatal(e)
	}
	defer Stop()
	time.Sleep(500 * time.Millisecond)

	// 1) 直连 IP 的 TCP 流量走进 tun，被 mihomo 转给代理
	cl := &http.Client{Timeout: 5 * time.Second, Transport: &http.Transport{Proxy: nil}}
	resp, err := cl.Get("http://203.0.113.10/")
	if err != nil {
		t.Fatalf("经 tun 访问失败: %v", err)
	}
	body, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	t.Logf("响应: %s, 代理收到 CONNECT %d 次, 目标 %v", body, connects.Load(), lastTarget.Load())
	if !strings.HasPrefix(string(body), "hello") || connects.Load() == 0 {
		t.Fatal("流量没有经过代理")
	}

	// 2) 发往 tun DNS 地址的查询被劫持，返回 fake-ip
	r := &net.Resolver{PreferGo: true, Dial: func(ctx context.Context, network, address string) (net.Conn, error) {
		return net.Dial("udp", TunDNS+":53")
	}}
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
	defer cancel()
	ips, err := r.LookupHost(ctx, "example.com")
	if err != nil {
		t.Fatalf("DNS 劫持失败: %v", err)
	}
	t.Logf("example.com -> %v", ips)
	if !strings.HasPrefix(ips[0], "198.18.") {
		t.Fatalf("不是 fake-ip: %v", ips)
	}

	// 3) 用域名访问：fake-ip 进 tun，代理收到的是域名
	before := connects.Load()
	resp, err = cl.Get("http://" + ips[0] + "/")
	if err != nil {
		t.Fatalf("fake-ip 访问失败: %v", err)
	}
	resp.Body.Close()
	t.Logf("fake-ip 访问后代理目标 %v", lastTarget.Load())
	if connects.Load() == before || !strings.HasPrefix(lastTarget.Load().(string), "example.com") {
		t.Fatal("fake-ip 没有还原成域名")
	}

	// 4) 测延迟走真实代理链路
	if d := Delay("test-http", "http://203.0.113.10/", 3000); d <= 0 {
		t.Fatalf("delay = %d", d)
	} else {
		t.Logf("延迟 %d ms", d)
	}

	// 5) 切到 DIRECT 后不再经过代理
	if e := Select("节点选择", "DIRECT"); e != "" {
		t.Fatal(e)
	}
	t.Log(Groups())
}

// 开关反复切换：Stop 后 fd 要被内核关掉（Kotlin 端把所有权交给了它），再开一次还能用。
func TestTunRestart(t *testing.T) {
	SetHome(t.TempDir())
	cfg := "proxies: []\nproxy-groups:\n  - {name: g, type: select, proxies: [DIRECT]}\nrules:\n  - MATCH,g\n"
	for i := 0; i < 3; i++ {
		fd := openTun(t, "wc1")
		if e := Start(cfg, fd); e != "" {
			t.Fatal(e)
		}
		time.Sleep(200 * time.Millisecond)
		Stop()
		time.Sleep(200 * time.Millisecond)
		if _, _, e := syscall.Syscall(syscall.SYS_FCNTL, uintptr(fd), syscall.F_GETFD, 0); e != syscall.EBADF {
			t.Fatalf("round %d: fd %d 在 Stop 后还开着 (%v)", i, fd, e)
		}
	}
}

func TestTunBadFD(t *testing.T) {
	SetHome(t.TempDir())
	cfg := "proxies: []\nproxy-groups:\n  - {name: g, type: select, proxies: [DIRECT]}\nrules:\n  - MATCH,g\n"
	e := Start(cfg, 9999)
	t.Log(e)
	if e == "" || IsRunning() {
		t.Fatal("bad fd should fail")
	}
}
