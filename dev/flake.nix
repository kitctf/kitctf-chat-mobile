{
  description = "Local copy of the KITCTF Mattermost (same patched build) for app development";

  # The KITCTF infra repo. To test against a local checkout instead, pass
  #   --override-input infra 'git+file:///path/to/infra?dir=nixos'
  inputs.infra.url = "git+ssh://git@github.com/kitctf/infra?dir=nixos";

  outputs = { self, infra }:
    let
      system = "x86_64-linux";
      # Exactly the (patched) Mattermost that prod runs. Prod injects it through an overlay in
      # specialArgs, which `nixosConfigurations.nix-02.pkgs` does not carry, so take it from the config.
      prodMattermost = infra.nixosConfigurations.nix-02.config.services.mattermost.package;
      pkgs = import infra.inputs.nixpkgs {
        inherit system;
        config.allowUnfree = true;
        overlays = [ (final: prev: { mattermost = prodMattermost; }) ];
      };

      vm = infra.inputs.nixpkgs.lib.nixosSystem {
        inherit system;
        specialArgs.domain = "localhost";
        modules = [
          "${infra.inputs.nixpkgs}/nixos/modules/virtualisation/qemu-vm.nix"
          { nixpkgs.pkgs = pkgs; }
          # The real prod modules, so settings, plugins and the nginx /oauth/openid rewrite stay in sync.
          "${infra}/modules/mattermost"
          "${infra}/modules/nginx.nix"
          "${infra}/modules/postgresql.nix"
          ./vm.nix
        ];
      };
    in
    {
      packages.${system} = {
        default = vm.config.system.build.vm;
        mattermost = pkgs.mattermost;
      };
      apps.${system}.default = {
        type = "app";
        program = "${vm.config.system.build.vm}/bin/run-mattermost-dev-vm";
      };
    };
}
