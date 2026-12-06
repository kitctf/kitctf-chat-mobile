# Dev VM around the prod Mattermost module: no secrets, no TLS, a mock IdP instead of Keycloak.
{ config, lib, pkgs, ... }:

let
  idpPort = 8090;
  gifPort = 8091;

  # A CA for the mock Giphy API's certificate, trusted only inside the VM.
  giphyCerts = pkgs.runCommand "mock-giphy-certs" { nativeBuildInputs = [ pkgs.openssl ]; } ''
    mkdir $out
    openssl req -x509 -newkey rsa:2048 -nodes -days 3650 -subj "/CN=Mock Giphy CA" \
      -addext basicConstraints=critical,CA:TRUE -addext keyUsage=critical,keyCertSign \
      -keyout ca.key -out $out/ca.pem
    openssl req -newkey rsa:2048 -nodes -subj "/CN=api.giphy.com" -keyout $out/key.pem -out leaf.csr
    echo "subjectAltName=DNS:api.giphy.com" > ext
    openssl x509 -req -in leaf.csr -CA $out/ca.pem -CAkey ca.key -CAcreateserial -days 3650 -extfile ext -out $out/cert.pem
  '';
  socket = "/var/lib/mattermost/mattermost_local.socket";

  # A second call participant for testing the app's Calls support; see calls-bot/main.go and calls-bot.sh.
  callsBot = pkgs.buildGoModule {
    pname = "calls-bot";
    version = "0";
    src = ./calls-bot;
    vendorHash = "sha256-HpTVbi5EQg33ZQ2pew9vhabg4kdzofKaK4+69OeN/qM=";
  };
  # The speech sample Mattermost's own Calls load test uses.
  speechSample = pkgs.fetchurl {
    url = "https://raw.githubusercontent.com/mattermost/mattermost-plugin-calls/v1.12.3/lt/samples/speech_0.ogg";
    hash = "sha256-73wYqRBDnmU/g3KsWJ/bTbpcgWc2weXTsvMuXGq/XJY=";
  };
  mmctl = "${pkgs.mmctl}/bin/mmctl --local";
in
{
  # --- Stand-ins for the parts of prod we do not want --------------------------------------

  # Minimal replacement for sops-nix: the prod module only reads `sops.secrets.<name>.path`.
  options.sops.secrets = lib.mkOption {
    default = { };
    type = lib.types.attrsOf (lib.types.submodule ({ name, ... }: {
      freeformType = lib.types.attrs;
      options.path = lib.mkOption { default = "/run/secrets/${name}"; };
    }));
  };

  config = {
    system.stateVersion = "23.11"; # same as prod
    networking.hostName = "mattermost-dev";
    networking.firewall.enable = false;

    virtualisation = {
      memorySize = 3072;
      cores = 4;
      diskSize = 8192;
      graphics = false;
      diskImage = "./mattermost-dev.qcow2"; # relative to where you start the VM
      # Bound to the host's loopback only: the VM has passwordless root SSH.
      forwardPorts = [
        { from = "host"; host.address = "127.0.0.1"; host.port = 8065; guest.port = 80; } # nginx -> Mattermost, like prod
        { from = "host"; host.address = "127.0.0.1"; host.port = idpPort; guest.port = idpPort; } # mock IdP
        { from = "host"; host.address = "127.0.0.1"; host.port = gifPort; guest.port = gifPort; } # mock Giphy's GIFs
        { from = "host"; host.address = "127.0.0.1"; host.port = 2222; guest.port = 22; } # ssh
        # Calls media (WebRTC). The plugin advertises 10.0.2.2:8443, which the emulator and the VM itself both
        # reach as "the host's loopback", and that lands here.
        { from = "host"; proto = "udp"; host.address = "127.0.0.1"; host.port = 8443; guest.port = 8443; }
        { from = "host"; proto = "tcp"; host.address = "127.0.0.1"; host.port = 8443; guest.port = 8443; }
      ];
    };

    # Passwordless root, on the console and via `ssh -p 2222 root@localhost`.
    users.users.root.hashedPassword = "";
    services.getty.autologinUser = "root";
    services.openssh = {
      enable = true;
      settings.PermitRootLogin = "yes";
      settings.PermitEmptyPasswords = "yes";
    };
    security.pam.services.sshd.allowNullPassword = true;
    environment.variables.MMCTL_LOCAL_SOCKET_PATH = socket;
    environment.systemPackages = [
      pkgs.mmctl
      (pkgs.writeShellScriptBin "calls-bot" ''
        exec ${callsBot}/bin/calls-bot -audio ${speechSample} "$@"
      '')
    ];

    # Prod gets the GitLab/Keycloak settings from this secret env file; point it at the mock IdP.
    # Variables from an EnvironmentFile override the module's `Environment=` ones.
    # The plugin directories are the ones the NixOS module writes into its config file. Mattermost reads its config
    # from the database instead (MM_CONFIG), where a fresh one has `./client/plugins`, a read-only store path, and no
    # plugin starts.
    services.mattermost.environmentFile = lib.mkForce (pkgs.writeText "mattermost-dev.env" ''
      MM_SERVICESETTINGS_SITEURL=http://localhost:8065
      MM_SERVICESETTINGS_ENABLELOCALMODE=true
      MM_SERVICESETTINGS_LOCALMODESOCKETLOCATION=${socket}
      MM_SERVICESETTINGS_ENABLEUSERACCESSTOKENS=true
      MM_SERVICESETTINGS_ALLOWEDUNTRUSTEDINTERNALCONNECTIONS=127.0.0.1 localhost
      MM_PLUGINSETTINGS_DIRECTORY=/var/lib/mattermost/data/.plugins/server
      MM_PLUGINSETTINGS_CLIENTDIRECTORY=/var/lib/mattermost/data/.plugins/client
      MM_GITLABSETTINGS_ENABLE=true
      MM_GITLABSETTINGS_ID=mattermost
      MM_GITLABSETTINGS_SECRET=dev-secret
      MM_GITLABSETTINGS_SCOPE=openid profile email
      MM_GITLABSETTINGS_AUTHENDPOINT=http://localhost:${toString idpPort}/authorize
      MM_GITLABSETTINGS_TOKENENDPOINT=http://127.0.0.1:${toString idpPort}/token
      MM_GITLABSETTINGS_USERAPIENDPOINT=http://127.0.0.1:${toString idpPort}/userinfo
      MM_CALLS_ICE_HOST_OVERRIDE=10.0.2.2
      MM_CALLS_DEFAULT_ENABLED=true
    '');

    systemd.timers."reminder-weekly-reminder".enable = false;

    # Prod's `mattermost_config` DB predates PostgreSQL 15. On a fresh PG 16, `ensureDatabases`
    # leaves it owned by postgres, and Mattermost cannot create tables in its public schema.
    systemd.services.postgresql-setup.postStart = lib.mkAfter ''
      psql -tAc 'ALTER DATABASE "mattermost_config" OWNER TO "mattermost"'
    '';

    services.nginx.virtualHosts."chat.localhost" = {
      default = true;
      forceSSL = lib.mkForce false;
      enableACME = lib.mkForce false;
    };

    # --- Mock IdP -------------------------------------------------------------------------

    systemd.services.mock-idp = {
      wantedBy = [ "multi-user.target" ];
      environment.PORT = toString idpPort;
      serviceConfig = {
        ExecStart = "${pkgs.python3}/bin/python3 ${./mock-idp.py} ${./idp-users.json}";
        DynamicUser = true;
        Restart = "always";
      };
    };

    # --- Mock Giphy -----------------------------------------------------------------------
    # Prod's Giphy plugin calls https://api.giphy.com with an API key set in the System Console. Here the plugin
    # gets a dummy key and reaches a mock, which hands out GIFs served on http://localhost:${toString gifPort}.

    networking.hosts."127.0.0.1" = [ "api.giphy.com" ];
    security.pki.certificateFiles = [ "${giphyCerts}/ca.pem" ];

    systemd.services.mock-giphy = {
      wantedBy = [ "multi-user.target" ];
      environment.GIF_PORT = toString gifPort;
      serviceConfig = {
        ExecStart = "${pkgs.python3}/bin/python3 ${./mock-giphy.py} ${giphyCerts}/cert.pem ${giphyCerts}/key.pem";
        DynamicUser = true;
        AmbientCapabilities = [ "CAP_NET_BIND_SERVICE" ];
        Restart = "always";
      };
    };

    # --- Seed data: the team and channels the IdP users get joined to ------------------------

    systemd.services.mattermost-seed = {
      wantedBy = [ "multi-user.target" ];
      after = [ "mattermost.service" ];
      requires = [ "mattermost.service" ];
      environment.MMCTL_LOCAL_SOCKET_PATH = socket;
      serviceConfig = {
        Type = "oneshot";
        RemainAfterExit = true;
      };
      path = [ pkgs.curl ];
      script = ''
        until curl -fsS http://127.0.0.1:8065/api/v4/system/ping >/dev/null; do sleep 1; done
        until [ -S ${socket} ]; do sleep 1; done
        ${mmctl} team create --name kitctf --display-name KITCTF || true
        for ch in pwn web crypto; do
          ${mmctl} channel create --team kitctf --name "$ch" --display-name "$ch" || true
        done
        ${mmctl} channel create --team kitctf --name secret --display-name secret --private || true

        # Mattermost installs the plugins shortly after it starts.
        giphy=com.github.moussetc.mattermost.plugin.giphy
        for _ in $(seq 60); do ${mmctl} plugin list | grep -q "$giphy" && break; sleep 1; done
        echo "{\"PluginSettings\": {\"Plugins\": {\"$giphy\": {\"apikey\": \"dev-key\"}}}}" > /tmp/giphy.json
        ${mmctl} config patch /tmp/giphy.json || true
        ${mmctl} plugin enable "$giphy" || true
      '';
    };
  };
}
