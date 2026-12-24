package core

import (
	"encoding/json"
	"testing"
)

const sample = `
mixed-port: 7890
external-controller: 0.0.0.0:9090
proxies:
  - {name: hk-1, type: ss, server: 127.0.0.1, port: 1, cipher: aes-128-gcm, password: x}
  - {name: sg-1, type: ss, server: 127.0.0.1, port: 2, cipher: aes-128-gcm, password: x}
proxy-groups:
  - {name: 节点选择, type: select, proxies: [hk-1, sg-1, DIRECT]}
  - {name: 自动, type: url-test, proxies: [hk-1, sg-1], url: "https://www.gstatic.com/generate_204", interval: 300}
rules:
  - MATCH,节点选择
`

func TestFlow(t *testing.T) {
	SetHome(t.TempDir())
	if e := SetCrashFile(t.TempDir() + "/go.txt"); e != "" {
		t.Fatal(e)
	}
	if e := Validate("foo: [1"); e == "" {
		t.Fatal("bad yaml should fail")
	}
	if e := Validate("a: 1"); e == "" {
		t.Fatal("no proxies should fail")
	}
	if e := Validate(sample); e != "" {
		t.Fatal(e)
	}
	if e := Start(sample, 0); e != "" {
		t.Fatal(e)
	}
	var g struct {
		Groups []proxyInfo `json:"groups"`
	}
	out := Groups()
	if err := json.Unmarshal([]byte(out), &g); err != nil {
		t.Fatal(err)
	}
	t.Log(out)
	if len(g.Groups) != 2 || g.Groups[0].Name != "节点选择" || g.Groups[0].Now != "hk-1" {
		t.Fatalf("groups: %s", out)
	}
	if e := Select("节点选择", "sg-1"); e != "" {
		t.Fatal(e)
	}
	if e := Select("自动", "sg-1"); e == "" {
		t.Fatal("url-test should not be selectable")
	}
	if d := Delay("hk-1", "", 1500); d != -1 {
		t.Fatalf("dead node delay = %d", d)
	}
	t.Log(Traffic(), Version())
	Stop()
	if IsRunning() {
		t.Fatal("still running")
	}
}
