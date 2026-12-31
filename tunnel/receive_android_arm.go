//go:build android && arm

package main

import (
 "errors"
 "golang.zx2c4.com/wireguard/tun"
)

// The 32-bit Fire TV build only consumes the VPN. It needs no forwarding stack.
func newGateway(dialer)(tun.Device,error){return nil,errors.New("host requires arm64")}
