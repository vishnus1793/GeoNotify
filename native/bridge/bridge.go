package bridge

import (
	"context"
	"fmt"
	_ "github.com/mattn/go-sqlite3"
	"go.mau.fi/whatsmeow"
	"go.mau.fi/whatsmeow/proto/waE2E"
	"go.mau.fi/whatsmeow/store/sqlstore"
	"go.mau.fi/whatsmeow/types"
	"google.golang.org/protobuf/proto"
	"sync"
	"time"
)

var mu sync.Mutex
var client *whatsmeow.Client
var container *sqlstore.Container

func Init(path string) error {
	mu.Lock()
	defer mu.Unlock()
	if client != nil {
		return nil
	}
	ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
	defer cancel()
	db, err := sqlstore.New(ctx, "sqlite3", "file:"+path+"?_foreign_keys=on&_busy_timeout=5000", nil)
	if err != nil {
		return err
	}
	device, err := db.GetFirstDevice(ctx)
	if err != nil {
		db.Close()
		return err
	}
	container = db
	client = whatsmeow.NewClient(device, nil)
	return nil
}
func Linked() bool { mu.Lock(); defer mu.Unlock(); return client != nil && client.Store.ID != nil }
func Pair(phone string) (string, error) {
	mu.Lock()
	defer mu.Unlock()
	if client == nil {
		return "", fmt.Errorf("not initialized")
	}
	if client.Store.ID != nil {
		return "", fmt.Errorf("already linked")
	}
	client.Disconnect()
	ctx, _ := context.WithTimeout(context.Background(), 3*time.Minute)
	qr, err := client.GetQRChannel(ctx)
	if err != nil {
		return "", err
	}
	if err = client.Connect(); err != nil {
		return "", err
	}
	for event := range qr {
		if event.Event == "code" {
			return client.PairPhone(ctx, phone, true, whatsmeow.PairClientChrome, "Chrome (Linux)")
		}
	}
	return "", fmt.Errorf("pairing unavailable")
}
func ready() error {
	if client == nil || client.Store.ID == nil {
		return fmt.Errorf("not linked")
	}
	if !client.IsConnected() {
		if err := client.Connect(); err != nil {
			return err
		}
	}
	for i := 0; i < 40; i++ {
		if client.IsLoggedIn() {
			return nil
		}
		time.Sleep(250 * time.Millisecond)
	}
	return fmt.Errorf("not connected")
}

// Resolve a unique exact group title before any send attempt.
func Resolve(title string) (string, error) {
	mu.Lock()
	defer mu.Unlock()
	if err := ready(); err != nil {
		return "", err
	}
	ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
	defer cancel()
	groups, err := client.GetJoinedGroups(ctx)
	if err != nil {
		return "", err
	}
	var jid string
	for _, g := range groups {
		if g.Name == title {
			if jid != "" {
				return "", fmt.Errorf("ambiguous group title")
			}
			jid = g.JID.String()
		}
	}
	if jid == "" {
		return "", fmt.Errorf("group not found")
	}
	return jid, nil
}
func Send(jid string, message string) (string, error) {
	mu.Lock()
	defer mu.Unlock()
	if err := ready(); err != nil {
		return "", err
	}
	target, err := types.ParseJID(jid)
	if err != nil {
		return "", err
	}
	if target.Server != types.GroupServer {
		return "", fmt.Errorf("not a group")
	}
	ctx, cancel := context.WithTimeout(context.Background(), 25*time.Second)
	defer cancel()
	response, err := client.SendMessage(ctx, target, &waE2E.Message{Conversation: proto.String(message)})
	if err != nil {
		return "", err
	}
	return string(response.ID), nil
}
func Disconnect() {
	mu.Lock()
	defer mu.Unlock()
	if client != nil {
		client.Disconnect()
	}
}
