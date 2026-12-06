// calls-bot joins a Mattermost call as a second participant, so the app's Calls support can be tested
// without a second phone or a browser. It runs inside the dev VM (see ../calls-bot.sh), because the
// Calls RTC server there advertises 10.0.2.2, which only the VM and the Android emulator can reach.
//
// It logs in with a session token (the server is SSO only), joins or starts the call in a channel,
// and then either plays a speech sample on a loop, echoes back the audio it receives, or stays muted.
// Every few seconds it logs what it receives from the other participants, so a test can check that
// the app's microphone audio arrives without anyone listening.
package main

import (
	"context"
	"errors"
	"flag"
	"fmt"
	"io"
	"log/slog"
	"os"
	"os/signal"
	"strings"
	"sync"
	"sync/atomic"
	"syscall"
	"time"

	"github.com/mattermost/mattermost/server/public/model"
	"github.com/mattermost/rtcd/client"
	"github.com/pion/rtp"
	"github.com/pion/webrtc/v4"
	"github.com/pion/webrtc/v4/pkg/media"
	"github.com/pion/webrtc/v4/pkg/media/oggreader"
)

var opusCodec = webrtc.RTPCodecCapability{
	MimeType:    webrtc.MimeTypeOpus,
	ClockRate:   48000,
	Channels:    2,
	SDPFmtpLine: "minptime=10;useinbandfec=1",
}

type trackStats struct {
	id      string
	packets atomic.Int64
	bytes   atomic.Int64
}

func main() {
	siteURL := flag.String("url", "http://127.0.0.1", "Mattermost site URL, as seen from where the bot runs")
	token := flag.String("token", os.Getenv("MM_TOKEN"), "session token (default $MM_TOKEN)")
	channel := flag.String("channel", "", "channel to call in: a channel ID or team/name, e.g. kitctf/pwn")
	dm := flag.String("dm", "", "call in the direct message channel with this username instead")
	mode := flag.String("send", "speech", "what to send: speech (loop -audio), echo (send back what is received) or none")
	audio := flag.String("audio", "", "Ogg/Opus file to loop in speech mode")
	duration := flag.Duration("duration", 15*time.Minute, "leave the call after this long (0 = stay until killed)")
	statsEvery := flag.Duration("stats", 5*time.Second, "how often to log received audio")
	flag.Parse()

	log := slog.New(slog.NewTextHandler(os.Stdout, &slog.HandlerOptions{Level: slog.LevelInfo}))
	if err := run(log, *siteURL, *token, *channel, *dm, *mode, *audio, *duration, *statsEvery); err != nil {
		log.Error("calls-bot failed", "err", err)
		os.Exit(1)
	}
}

func run(log *slog.Logger, siteURL, token, channel, dm, mode, audio string, duration, statsEvery time.Duration) error {
	if token == "" {
		return errors.New("no token: pass -token or set MM_TOKEN")
	}
	if (channel == "") == (dm == "") {
		return errors.New("pass exactly one of -channel and -dm")
	}
	if mode != "speech" && mode != "echo" && mode != "none" {
		return fmt.Errorf("unknown -send mode %q", mode)
	}
	if mode == "speech" && audio == "" {
		return errors.New("speech mode needs -audio")
	}

	api := model.NewAPIv4Client(siteURL)
	api.SetToken(token)
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()

	me, _, err := api.GetMe(ctx, "")
	if err != nil {
		return fmt.Errorf("token rejected: %w", err)
	}
	channelID, err := resolveChannel(ctx, api, me, channel, dm)
	if err != nil {
		return err
	}
	log = log.With("user", me.Username, "channel", channelID)

	calls, err := client.New(client.Config{SiteURL: siteURL, AuthToken: token, ChannelID: channelID},
		client.WithLogger(slog.New(slog.NewTextHandler(os.Stderr, &slog.HandlerOptions{Level: slog.LevelWarn}))))
	if err != nil {
		return fmt.Errorf("creating calls client: %w", err)
	}

	var echoTrack *webrtc.TrackLocalStaticRTP
	var statsMu sync.Mutex
	var stats []*trackStats

	on := func(ev client.EventType, h client.EventHandler) {
		if err := calls.On(ev, h); err != nil {
			log.Error("subscribing failed", "event", ev, "err", err)
			os.Exit(1)
		}
	}
	on(client.WSCallJoinEvent, func(any) error { log.Info("joined call"); return nil })
	on(client.WSCallUnmutedEvent, func(s any) error { log.Info("participant unmuted", "session", s); return nil })
	on(client.WSCallMutedEvent, func(s any) error { log.Info("participant muted", "session", s); return nil })
	on(client.RTCDisconnectEvent, func(any) error { log.Warn("media connection lost"); return nil })
	on(client.RTCConnectEvent, func(any) error {
		log.Info("media connected", "send", mode)
		switch mode {
		case "speech":
			go playLoop(log, calls, audio)
		case "echo":
			t, err := webrtc.NewTrackLocalStaticRTP(opusCodec, "audio", "voice_"+model.NewId())
			if err != nil {
				return err
			}
			echoTrack = t
			if err := calls.Unmute(t); err != nil {
				log.Error("unmute failed", "err", err)
			}
		}
		return nil
	})
	on(client.RTCTrackEvent, func(ctx any) error {
		track, _ := ctx.(map[string]any)["track"].(*webrtc.TrackRemote)
		if track == nil {
			return nil
		}
		st := &trackStats{id: track.StreamID()}
		statsMu.Lock()
		stats = append(stats, st)
		statsMu.Unlock()
		log.Info("receiving track", "kind", track.Kind().String(), "codec", track.Codec().MimeType, "stream", st.id)
		go func() {
			for {
				pkt, _, err := track.ReadRTP()
				if err != nil {
					if !errors.Is(err, io.EOF) {
						log.Warn("track ended", "stream", st.id, "err", err)
					}
					return
				}
				st.packets.Add(1)
				st.bytes.Add(int64(len(pkt.Payload)))
				if echoTrack != nil && track.Kind() == webrtc.RTPCodecTypeAudio {
					_ = echoTrack.WriteRTP(&rtp.Packet{Header: rtp.Header{Version: 2, Marker: pkt.Marker,
						SequenceNumber: pkt.SequenceNumber, Timestamp: pkt.Timestamp}, Payload: pkt.Payload})
				}
			}
		}()
		return nil
	})

	closed := make(chan struct{})
	on(client.CloseEvent, func(any) error { close(closed); return nil })
	failed := make(chan error, 1)
	on(client.ErrorEvent, func(e any) error {
		err, _ := e.(error)
		select {
		case failed <- err:
		default:
		}
		return nil
	})

	if err := calls.Connect(); err != nil {
		return fmt.Errorf("connecting: %w", err)
	}

	// Received-audio report. Opus sends about 50 packets a second. The size per packet hints at the
	// content: the speech sample here averages about 170 bytes, the emulator's microphone about 35.
	ticker := time.NewTicker(statsEvery)
	defer ticker.Stop()
	prev := map[*trackStats][2]int64{}
	report := func() {
		statsMu.Lock()
		defer statsMu.Unlock()
		if len(stats) == 0 {
			log.Info("receiving nothing yet")
		}
		for _, st := range stats {
			p, b := st.packets.Load(), st.bytes.Load()
			dp, db := p-prev[st][0], b-prev[st][1]
			prev[st] = [2]int64{p, b}
			avg := int64(0)
			if dp > 0 {
				avg = db / dp
			}
			level := "quiet"
			if dp == 0 {
				level = "nothing"
			} else if avg >= 80 {
				level = "loud"
			}
			log.Info("received", "stream", st.id, "packets", dp, "avg_payload_bytes", avg, "level", level)
		}
	}

	var timeout <-chan time.Time
	if duration > 0 {
		timeout = time.After(duration)
	}
	sig := make(chan os.Signal, 1)
	signal.Notify(sig, os.Interrupt, syscall.SIGTERM, syscall.SIGHUP)
	for {
		select {
		case <-ticker.C:
			report()
			continue
		case err := <-failed:
			_ = calls.Close()
			return fmt.Errorf("call failed: %w", err)
		case <-closed:
			log.Info("call closed")
			return nil
		case <-timeout:
		case <-sig:
		}
		break
	}
	log.Info("leaving call")
	if err := calls.Close(); err != nil {
		return err
	}
	select {
	case <-closed:
	case <-time.After(5 * time.Second):
	}
	return nil
}

func resolveChannel(ctx context.Context, api *model.Client4, me *model.User, channel, dm string) (string, error) {
	if dm != "" {
		other, _, err := api.GetUserByUsername(ctx, dm, "")
		if err != nil {
			return "", fmt.Errorf("user %q: %w", dm, err)
		}
		ch, _, err := api.CreateDirectChannel(ctx, me.Id, other.Id)
		if err != nil {
			return "", fmt.Errorf("direct channel with %q: %w", dm, err)
		}
		return ch.Id, nil
	}
	team, name, ok := strings.Cut(channel, "/")
	if !ok {
		return channel, nil
	}
	ch, _, err := api.GetChannelByNameForTeamName(ctx, name, team, "")
	if err != nil {
		return "", fmt.Errorf("channel %q: %w", channel, err)
	}
	return ch.Id, nil
}

// playLoop unmutes with a track that plays an Ogg/Opus file over and over.
func playLoop(log *slog.Logger, calls *client.Client, path string) {
	track, err := webrtc.NewTrackLocalStaticSample(opusCodec, "audio", "voice_"+model.NewId())
	if err != nil {
		log.Error("creating track", "err", err)
		return
	}
	f, err := os.Open(path)
	if err != nil {
		log.Error("opening audio", "err", err)
		return
	}
	defer f.Close()
	ogg, _, err := oggreader.NewWith(f)
	if err != nil {
		log.Error("reading audio", "err", err)
		return
	}
	if err := calls.Unmute(track); err != nil {
		log.Error("unmute failed", "err", err)
		return
	}

	var lastGranule uint64
	ticker := time.NewTicker(20 * time.Millisecond)
	defer ticker.Stop()
	for ; ; <-ticker.C {
		page, header, err := ogg.ParseNextPage()
		if errors.Is(err, io.EOF) {
			_, _ = f.Seek(0, io.SeekStart)
			ogg.ResetReader(func(int64) io.Reader { return f })
			lastGranule = 0
			page, header, err = ogg.ParseNextPage()
		}
		if err != nil {
			log.Error("reading audio", "err", err)
			return
		}
		if strings.HasPrefix(string(page), "OpusHead") || strings.HasPrefix(string(page), "OpusTags") {
			continue // header pages after a rewind, not audio
		}
		samples := header.GranulePosition - lastGranule
		lastGranule = header.GranulePosition
		if err := track.WriteSample(media.Sample{Data: page, Duration: time.Duration(samples) * time.Second / 48000}); err != nil {
			log.Warn("writing audio", "err", err)
		}
	}
}
