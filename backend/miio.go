package main

// The miIO protocol that Xiaomi devices speak on the local network: JSON over UDP port 54321,
// encrypted with a key derived from the device's token. It matches python-miio's miio/protocol.py.

import (
	"bytes"
	"context"
	"crypto/aes"
	"crypto/cipher"
	"crypto/md5"
	"encoding/binary"
	"encoding/json"
	"errors"
	"net"
	"sync"
	"time"
)

var (
	errVacuumUnreachable = errors.New("The vacuum didn't answer. Check that it is on this Wi-Fi.")
	errVacuumMute        = errors.New("The vacuum didn't answer the request. If this keeps happening, check the vacuum token in the backend settings.")
	errVacuumToken       = errors.New("The vacuum's reply couldn't be read. Check the vacuum token in the backend settings.")
)

const headerSize = 32

// Miio talks to one device, found by its ID because its address can change.
type Miio struct {
	mu        sync.Mutex
	id        uint32
	token     []byte
	hint      string // address to try before broadcasting, may be empty
	port      int
	broadcast string
	timeout   time.Duration

	last      string // address that answered last
	requestID int
}

func NewMiio(id uint32, token []byte, hint string) *Miio {
	return &Miio{
		id: id, token: token, hint: hint,
		port: 54321, broadcast: "255.255.255.255", timeout: 2 * time.Second,
		requestID: int(time.Now().Unix() % 9000),
	}
}

// Call sends one request and decodes its result. Only a property read is sent again when its reply
// is lost: a repeated action could undo a newer one.
func (m *Miio) Call(ctx context.Context, method string, params, result any) error {
	m.mu.Lock()
	defer m.mu.Unlock()
	conn, err := net.ListenUDP("udp4", nil) // Go allows broadcast on UDP sockets.
	if err != nil {
		return errVacuumUnreachable
	}
	defer conn.Close()

	addr, stamp, err := m.find(ctx, conn)
	if err != nil {
		return err
	}
	found := time.Now()

	m.requestID = m.requestID%9999 + 1
	body, err := json.Marshal(map[string]any{"id": m.requestID, "method": method, "params": params})
	if err != nil {
		return err
	}
	sends := 1
	if method == "get_properties" {
		sends = 2
	}
	failure := errVacuumMute
	buf := make([]byte, 65535)
	for ; sends > 0 && ctx.Err() == nil; sends-- {
		now := stamp + uint32(time.Since(found)/time.Second) + 1
		if _, err := conn.WriteToUDP(encodePacket(m.id, now, m.token, body), addr); err != nil {
			return errVacuumUnreachable
		}
		conn.SetReadDeadline(m.deadline(ctx))
		for {
			n, _, err := conn.ReadFromUDP(buf)
			if err != nil {
				break
			}
			if n <= headerSize || binary.BigEndian.Uint32(buf[8:]) != m.id {
				continue
			}
			plain, err := decodePacket(buf[:n], m.token)
			if err != nil {
				failure = errVacuumToken
				continue
			}
			var reply struct {
				ID     int             `json:"id"`
				Result json.RawMessage `json:"result"`
				Error  json.RawMessage `json:"error"`
			}
			if json.Unmarshal(plain, &reply) != nil || reply.ID != m.requestID {
				continue // a late reply to an earlier request
			}
			if (reply.Error != nil && string(reply.Error) != "null") || json.Unmarshal(reply.Result, result) != nil {
				return errRefused
			}
			return nil
		}
	}
	return failure
}

// find says hello, which needs no token, and returns the device's address and clock.
func (m *Miio) find(ctx context.Context, conn *net.UDPConn) (*net.UDPAddr, uint32, error) {
	hello := append([]byte{0x21, 0x31, 0x00, 0x20}, bytes.Repeat([]byte{0xff}, 28)...)
	buf := make([]byte, 1024)
	for _, host := range []string{m.last, m.hint, m.broadcast, m.broadcast, m.broadcast} {
		if ctx.Err() != nil {
			break
		}
		ip := net.ParseIP(host)
		if ip == nil {
			continue
		}
		if _, err := conn.WriteToUDP(hello, &net.UDPAddr{IP: ip, Port: m.port}); err != nil {
			continue
		}
		conn.SetReadDeadline(m.deadline(ctx))
		for {
			n, from, err := conn.ReadFromUDP(buf)
			if err != nil {
				break
			}
			if n == headerSize && binary.BigEndian.Uint32(buf[8:]) == m.id {
				m.last = from.IP.String()
				return from, binary.BigEndian.Uint32(buf[12:]), nil
			}
		}
	}
	return nil, 0, errVacuumUnreachable
}

func (m *Miio) deadline(ctx context.Context) time.Time {
	d := time.Now().Add(m.timeout)
	if limit, ok := ctx.Deadline(); ok && limit.Before(d) {
		return limit
	}
	return d
}

func keyIV(token []byte) (key, iv []byte) {
	k := md5.Sum(token)
	v := md5.Sum(append(k[:], token...))
	return k[:], v[:]
}

func checksum(header, token, sealed []byte) [md5.Size]byte {
	return md5.Sum(bytes.Join([][]byte{header[:16], token, sealed}, nil))
}

func encodePacket(deviceID, stamp uint32, token, plaintext []byte) []byte {
	key, iv := keyIV(token)
	block, _ := aes.NewCipher(key) // the key is always 16 bytes
	data := append(bytes.Clone(plaintext), 0)
	pad := aes.BlockSize - len(data)%aes.BlockSize
	data = append(data, bytes.Repeat([]byte{byte(pad)}, pad)...)
	cipher.NewCBCEncrypter(block, iv).CryptBlocks(data, data)

	packet := make([]byte, headerSize, headerSize+len(data))
	binary.BigEndian.PutUint16(packet, 0x2131)
	binary.BigEndian.PutUint16(packet[2:], uint16(headerSize+len(data)))
	binary.BigEndian.PutUint32(packet[8:], deviceID)
	binary.BigEndian.PutUint32(packet[12:], stamp)
	sum := checksum(packet, token, data)
	copy(packet[16:], sum[:])
	return append(packet, data...)
}

var errBadPacket = errors.New("bad packet")

func decodePacket(packet, token []byte) ([]byte, error) {
	if len(packet) <= headerSize || (len(packet)-headerSize)%aes.BlockSize != 0 {
		return nil, errBadPacket
	}
	sealed := packet[headerSize:]
	if sum := checksum(packet, token, sealed); !bytes.Equal(sum[:], packet[16:headerSize]) {
		return nil, errBadPacket
	}
	key, iv := keyIV(token)
	block, _ := aes.NewCipher(key)
	data := make([]byte, len(sealed))
	cipher.NewCBCDecrypter(block, iv).CryptBlocks(data, sealed)
	pad := int(data[len(data)-1])
	if pad == 0 || pad > aes.BlockSize {
		return nil, errBadPacket
	}
	return bytes.TrimRight(data[:len(data)-pad], "\x00"), nil
}
