// Package core 是给 Wear OS 用的 mihomo 薄封装，由 gomobile bind 编成 AAR。
//
// 只暴露手表需要的几件事：校验配置、启动（接管 VpnService 给的 tun fd）、停止、
// 列出代理组、切换节点、测延迟、读流量。参数和返回值都是 gomobile 支持的基本类型，
// 列表类数据用 JSON 字符串传。
package core

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"runtime/debug"
	"sync"
	"time"

	"github.com/metacubex/mihomo/adapter/outboundgroup"
	"github.com/metacubex/mihomo/component/profile/cachefile"
	C "github.com/metacubex/mihomo/constant"
	"github.com/metacubex/mihomo/hub/executor"
	"github.com/metacubex/mihomo/listener"
	LC "github.com/metacubex/mihomo/listener/config"
	"github.com/metacubex/mihomo/log"
	"github.com/metacubex/mihomo/tunnel"
	"github.com/metacubex/mihomo/tunnel/statistic"
	"gopkg.in/yaml.v3"
)

// 与 Kotlin 端 VpnService.Builder 保持一致。
const (
	TunAddress = "198.18.0.1"
	TunPrefix  = 30
	TunDNS     = "198.18.0.2"
	TunMTU     = 1500
	fakeIPCIDR = "198.18.0.1/16"
)

var (
	mu      sync.Mutex
	running bool
	homeDir string
)

// SetHome 设置 mihomo 的工作目录（放缓存、GeoIP 数据库、provider 缓存）。
func SetHome(dir string) {
	mu.Lock()
	defer mu.Unlock()
	homeDir = dir
	_ = os.MkdirAll(dir, 0o700)
	C.SetHomeDir(dir)
	C.SetConfig(filepath.Join(dir, "config.yaml"))
	// 手表内存小，让 GC 更积极一些。
	debug.SetGCPercent(50)
}

var crashFile *os.File

// SetCrashFile 让 Go 运行时崩溃（panic、fatal error）时把堆栈写进这个文件，
// 应用下次启动时可以读出来给用户看，不用连 adb 抓日志。
func SetCrashFile(path string) string {
	mu.Lock()
	defer mu.Unlock()
	f, err := os.OpenFile(path, os.O_CREATE|os.O_WRONLY|os.O_APPEND, 0o600)
	if err != nil {
		return err.Error()
	}
	if err := debug.SetCrashOutput(f, debug.CrashOptions{}); err != nil {
		_ = f.Close()
		return err.Error()
	}
	if crashFile != nil {
		_ = crashFile.Close()
	}
	crashFile = f
	return ""
}

// guard 把导出函数里的 panic 变成错误信息返回给界面，而不是让整个应用闪退。
func guard(out *string) {
	if r := recover(); r != nil {
		*out = fmt.Sprintf("内核出错：%v\n%s", r, debug.Stack())
	}
}

// Version 返回内核版本。
func Version() string { return C.Version }

// Validate 只解析不启动，返回空串表示配置可用，否则返回错误信息。
func Validate(raw string) (out string) {
	defer guard(&out)
	buf, err := prepare([]byte(raw), 0)
	if err != nil {
		return err.Error()
	}
	if _, err := executor.ParseWithBytes(buf); err != nil {
		return err.Error()
	}
	return ""
}

// Start 用给定配置和 tun 文件描述符启动内核。返回空串表示成功。
func Start(raw string, fd int) (out string) {
	mu.Lock()
	defer mu.Unlock()
	defer guard(&out)
	if homeDir == "" {
		return "home dir not set"
	}
	buf, err := prepare([]byte(raw), fd)
	if err != nil {
		return err.Error()
	}
	cfg, err := executor.ParseWithBytes(buf)
	if err != nil {
		return err.Error()
	}
	executor.ApplyConfig(cfg, true)
	running = true
	// tun 建不起来时 mihomo 只打日志，这里查一下并把错误交还给界面。
	if fd > 0 && !listener.LastTunConf.Enable {
		stopLocked()
		return "TUN 启动失败，请重新打开代理"
	}
	return ""
}

// Stop 关闭 tun 和所有连接。
func Stop() {
	mu.Lock()
	defer mu.Unlock()
	stopLocked()
}

func stopLocked() {
	if !running {
		return
	}
	statistic.DefaultManager.Range(func(c statistic.Tracker) bool {
		_ = c.Close()
		return true
	})
	executor.Shutdown()
	// Shutdown 关掉了 tun，但 mihomo 还记着上一次的 tun 配置；下一次 Start 如果拿到同号的 fd，
	// 它会以为配置没变而不重建 tun。清掉这份记录。
	listener.LastTunConf = LC.Tun{}
	tunnel.OnSuspend()
	running = false
	debug.FreeOSMemory()
}

// IsRunning 内核是否在跑。
func IsRunning() bool {
	mu.Lock()
	defer mu.Unlock()
	return running
}

type proxyInfo struct {
	Name  string   `json:"name"`
	Type  string   `json:"type"`
	Now   string   `json:"now,omitempty"`
	All   []string `json:"all,omitempty"`
	Delay int      `json:"delay"` // 最近一次测速，0 表示没测过或失败
}

// Groups 返回可在手表上展示的代理组（Selector / URLTest / Fallback / LoadBalance），
// 以及组内各节点的最近延迟，JSON：{"groups":[...],"proxies":{name:{...}}}。
func Groups() string {
	proxies := tunnel.Proxies()
	groups := []proxyInfo{}
	nodes := map[string]proxyInfo{}
	// 按配置文件里的顺序输出：GLOBAL 的 all 列表就是这个顺序。
	order := []string{}
	if g, ok := proxies["GLOBAL"]; ok {
		if ga, ok := g.Adapter().(outboundgroup.ProxyGroup); ok {
			for _, p := range ga.Proxies() {
				order = append(order, p.Name())
			}
		}
	}
	seen := map[string]bool{}
	add := func(name string) {
		p, ok := proxies[name]
		if !ok || seen[name] {
			return
		}
		seen[name] = true
		pg, ok := p.Adapter().(outboundgroup.ProxyGroup)
		if !ok || pg.Hidden() {
			return
		}
		gi := proxyInfo{Name: name, Type: p.Type().String(), Now: pg.Now()}
		for _, m := range pg.Proxies() {
			gi.All = append(gi.All, m.Name())
			if _, done := nodes[m.Name()]; !done {
				nodes[m.Name()] = proxyInfo{Name: m.Name(), Type: m.Type().String(), Delay: lastDelay(m)}
			}
		}
		groups = append(groups, gi)
	}
	for _, n := range order {
		add(n)
	}
	for n := range proxies {
		if n != "GLOBAL" {
			add(n)
		}
	}
	out, _ := json.Marshal(map[string]any{"groups": groups, "proxies": nodes})
	return string(out)
}

func lastDelay(p C.Proxy) int {
	h := p.DelayHistory()
	if len(h) == 0 {
		return 0
	}
	return int(h[len(h)-1].Delay)
}

// Select 在 Selector 组里选中节点，并记到缓存里，下次启动还是它。
func Select(group, name string) (out string) {
	defer guard(&out)
	p, ok := tunnel.Proxies()[group]
	if !ok {
		return "group not found"
	}
	s, ok := p.Adapter().(outboundgroup.SelectAble)
	if !ok || p.Type() != C.Selector {
		return "group is not a selector"
	}
	if err := s.Set(name); err != nil {
		return err.Error()
	}
	cachefile.Cache().SetSelected(group, name)
	return ""
}

// Delay 测单个节点延迟，返回毫秒；失败或超时返回 -1。只在用户点了才调用，不做定时测速。
func Delay(name, url string, timeoutMs int) int {
	p, ok := tunnel.Proxies()[name]
	if !ok {
		return -1
	}
	if url == "" {
		url = "https://www.gstatic.com/generate_204"
	}
	ctx, cancel := context.WithTimeout(context.Background(), time.Duration(timeoutMs)*time.Millisecond)
	defer cancel()
	d, err := p.URLTest(ctx, url, nil)
	if err != nil || d == 0 {
		return -1
	}
	return int(d)
}

// Traffic 返回 "上行总字节,下行总字节"。
func Traffic() string {
	up, down := statistic.DefaultManager.Total()
	return fmt.Sprintf("%d,%d", up, down)
}

// prepare 在用户配置上覆盖手表需要的设置：接管 VpnService 的 tun、关掉没用的监听和
// 外部控制、调低日志、关掉进程查找。这些是为了省电和避免和系统冲突。
func prepare(raw []byte, fd int) ([]byte, error) {
	var m map[string]any
	if err := yaml.Unmarshal(raw, &m); err != nil {
		return nil, fmt.Errorf("配置不是合法的 YAML: %w", err)
	}
	if m == nil {
		return nil, errors.New("配置为空")
	}
	if _, ok := m["proxies"]; !ok {
		if _, ok := m["proxy-providers"]; !ok {
			return nil, errors.New("配置里没有 proxies 或 proxy-providers")
		}
	}

	// 本地监听端口全部关掉，流量只走 tun。
	for _, k := range []string{"port", "socks-port", "redir-port", "tproxy-port", "mixed-port"} {
		delete(m, k)
	}
	delete(m, "listeners")
	m["allow-lan"] = false
	m["external-controller"] = ""
	delete(m, "external-controller-tls")
	delete(m, "external-controller-unix")
	delete(m, "external-ui")
	m["log-level"] = "warning"
	m["find-process-mode"] = "off"
	m["ipv6"] = false

	profile, _ := m["profile"].(map[string]any)
	if profile == nil {
		profile = map[string]any{}
	}
	profile["store-selected"] = true
	m["profile"] = profile

	dns, _ := m["dns"].(map[string]any)
	if dns == nil {
		dns = map[string]any{
			"nameserver":         []string{"https://1.1.1.1/dns-query", "https://8.8.8.8/dns-query"},
			"default-nameserver": []string{"1.1.1.1", "8.8.8.8"},
		}
	}
	dns["enable"] = true
	dns["ipv6"] = false
	delete(dns, "listen")
	if mode, _ := dns["enhanced-mode"].(string); mode == "" || mode == "fake-ip" {
		dns["enhanced-mode"] = "fake-ip"
		// tun 地址取自 fake-ip-range，固定下来好让 Kotlin 端的 VpnService 用同一个地址。
		dns["fake-ip-range"] = fakeIPCIDR
	}
	m["dns"] = dns

	tun := map[string]any{
		"enable":                true,
		"stack":                 "gvisor",
		"dns-hijack":            []string{"any:53"},
		"auto-route":            false,
		"auto-detect-interface": false,
		"mtu":                   TunMTU,
	}
	if fd > 0 {
		tun["file-descriptor"] = fd
	} else {
		tun["enable"] = false
	}
	m["tun"] = tun

	return yaml.Marshal(m)
}

func init() {
	log.SetLevel(log.WARNING)
}
