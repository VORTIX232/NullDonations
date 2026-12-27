package eu.nullstudio.nulldonations;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public final class NullDonations extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private Economy economy;
    private File historyFile, giveawayFile;
    private final Map<UUID, Giveaway> giveaways = new LinkedHashMap<>();
    private final Map<UUID, Long> lastNotice = new HashMap<>();
    private boolean enabled;

    @Override public void onEnable() {
        saveDefaultConfig();
        historyFile = new File(getDataFolder(), "donations.csv");
        giveawayFile = new File(getDataFolder(), "giveaways.yml");
        enabled = getConfig().getBoolean("settings.enabled", true);
        setupEconomy(); loadGiveaways();
        Objects.requireNonNull(getCommand("donate")).setExecutor(this);
        Objects.requireNonNull(getCommand("nulldonations")).setExecutor(this);
        Objects.requireNonNull(getCommand("nulldonations")).setTabCompleter(this);
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("NullDonations enabled. /donate uses Vault transactions; it does not intercept other plugins' /pay commands.");
    }
    private boolean setupEconomy() {
        if (Bukkit.getPluginManager().getPlugin("Vault") == null) return false;
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) return false; economy = rsp.getProvider(); return economy != null;
    }
    @Override public void onDisable() { saveGiveaways(); }
    private String msg(String path) { return color(getConfig().getString("messages." + path, "&cMissing message: " + path)); }
    private String color(String s) { return ChatColor.translateAlternateColorCodes('&', s == null ? "" : s); }
    private String money(double amount) { return getConfig().getString("settings.currency-symbol", "$") + String.format(Locale.US, "%,.2f", amount); }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("donate")) {
            if (!(sender instanceof Player p)) { sender.sendMessage("Players only."); return true; }
            if (!enabled) { p.sendMessage(msg("disabled")); return true; }
            if (economy == null && !setupEconomy()) { p.sendMessage(msg("economy-missing")); return true; }
            if (args.length != 1) { p.sendMessage(color("&eUsage: /donate <amount>")); return true; }
            double amount; try { amount = Double.parseDouble(args[0]); } catch (NumberFormatException ex) { p.sendMessage(msg("invalid-amount")); return true; }
            double min = getConfig().getDouble("settings.minimum-donation", 1), max = getConfig().getDouble("settings.maximum-donation", 100000);
            if (!Double.isFinite(amount) || amount < min || amount > max || amount <= 0) { p.sendMessage(msg("invalid-amount")); return true; }
            String recipient = getConfig().getString("settings.recipient", "CHANGE_ME");
            if (recipient.equalsIgnoreCase("CHANGE_ME") || Bukkit.getOfflinePlayer(recipient).getName() == null) { p.sendMessage(color("&cSet settings.recipient in config.yml to an existing account.")); return true; }
            // Withdraw once, then deposit once. Roll back the withdrawal if deposit fails.
            var withdraw = economy.withdrawPlayer(p, amount);
            if (!withdraw.transactionSuccess()) { p.sendMessage(color("&cPayment failed: insufficient funds or economy error.")); return true; }
            var deposit = economy.depositPlayer(Bukkit.getOfflinePlayer(recipient), amount);
            if (!deposit.transactionSuccess()) { economy.depositPlayer(p, amount); p.sendMessage(color("&cDonation failed; the withdrawal was refunded.")); getLogger().warning("Recipient deposit failed; refund attempted for " + p.getName()); return true; }
            record(p.getName(), amount, "SUCCESS"); p.sendMessage(msg("donation-success").replace("{amount}", money(amount))); notifyDonation(p.getName(), amount); return true;
        }
        if (args.length == 0) { if (sender instanceof Player p) openMenu(p); else sender.sendMessage("/nd help"); return true; }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("help")) { sender.sendMessage(color("&b/nd menu &7| &b/nd toggle &7| &b/nd reload &7| &b/nd history &7| &b/nd create <prize> <minutes> <winners> &7| &b/nd end <id>")); return true; }
        if (sub.equals("menu") && sender instanceof Player p) { if (!p.hasPermission("nulldonations.admin")) { p.sendMessage(msg("no-permission")); return true; } openMenu(p); return true; }
        if (!sender.hasPermission("nulldonations.admin") && !(sub.equals("history") && sender.hasPermission("nulldonations.history"))) { sender.sendMessage(msg("no-permission")); return true; }
        switch (sub) {
            case "toggle" -> { enabled = !enabled; getConfig().set("settings.enabled", enabled); saveConfig(); sender.sendMessage(color("&aDonations enabled: " + enabled)); }
            case "reload" -> { reloadConfig(); enabled = getConfig().getBoolean("settings.enabled", true); setupEconomy(); sender.sendMessage(color("&aConfiguration reloaded.")); }
            case "history" -> showHistory(sender);
            case "create" -> { if (args.length < 4) { sender.sendMessage("/nd create <prize> <minutes> <winners>"); return true; } try { int minutes = Integer.parseInt(args[args.length-2]), winners = Integer.parseInt(args[args.length-1]); String prize = String.join(" ", Arrays.copyOfRange(args,1,args.length-2)); if (minutes < 1 || winners < 1 || winners > 20 || prize.isBlank()) throw new IllegalArgumentException(); Giveaway g = new Giveaway(UUID.randomUUID(), prize, winners, System.currentTimeMillis()+minutes*60_000L); giveaways.put(g.id,g); saveGiveaways(); sender.sendMessage(color("&aGiveaway created: " + g.id.toString().substring(0,8) + ". Players enter with /nd enter " + g.id.toString().substring(0,8))); } catch (Exception e) { sender.sendMessage(color("&cInvalid values. Minutes >= 1, winners 1-20.")); } }
            case "end" -> { if (args.length < 2) { sender.sendMessage("/nd end <id>"); return true; } Giveaway g = findGiveaway(args[1]); if (g == null) { sender.sendMessage(color("&cGiveaway not found.")); return true; } finishGiveaway(g, sender); }
            case "cancel" -> { if (args.length < 2) return true; Giveaway g = findGiveaway(args[1]); if (g == null) { sender.sendMessage(color("&cGiveaway not found.")); return true; } giveaways.remove(g.id); saveGiveaways(); sender.sendMessage(color("&cGiveaway cancelled.")); }
            case "enter" -> { if (!(sender instanceof Player p)) return true; if (args.length < 2) return true; Giveaway g = findGiveaway(args[1]); if (g == null || g.ended || g.endAt < System.currentTimeMillis()) { p.sendMessage(color("&cThat giveaway is not active.")); return true; } String perm = getConfig().getString("giveaways.entry-permission", ""); if (!perm.isBlank() && !p.hasPermission(perm)) { p.sendMessage(msg("no-permission")); return true; } if (g.entries.add(p.getUniqueId())) { saveGiveaways(); p.sendMessage(color("&aYou entered the giveaway: &e" + g.prize)); } else p.sendMessage(color("&eYou already entered.")); }
            default -> sender.sendMessage("/nd help");
        } return true;
    }
    private Giveaway findGiveaway(String id) { for (Giveaway g : giveaways.values()) if (g.id.toString().equalsIgnoreCase(id) || g.id.toString().startsWith(id)) return g; return null; }
    private void finishGiveaway(Giveaway g, CommandSender sender) { g.ended=true; giveaways.remove(g.id); saveGiveaways(); List<UUID> pool = new ArrayList<>(g.entries); Collections.shuffle(pool); int n=Math.min(g.winners,pool.size()); if (n==0) Bukkit.broadcastMessage(color("&6[Giveaway] &7No entries for: &e"+g.prize)); else { List<String> names=new ArrayList<>(); for(int i=0;i<n;i++){ var op=Bukkit.getOfflinePlayer(pool.get(i)); names.add(op.getName()==null?pool.get(i).toString():op.getName()); } Bukkit.broadcastMessage(color("&6[Giveaway] &aWinner(s): &e"+String.join(", ",names)+" &7- Prize: &b"+g.prize)); } sender.sendMessage(color("&aGiveaway ended.")); }
    private void record(String player,double amount,String status) { try { if(!historyFile.exists()) Files.writeString(historyFile.toPath(),"player,amount,epoch,status\n"); String safe=player.replace(",","_"); Files.writeString(historyFile.toPath(),safe+","+amount+","+Instant.now().toEpochMilli()+","+status+"\n",java.nio.file.StandardOpenOption.APPEND); } catch(IOException e){getLogger().severe("Could not write donation history: "+e.getMessage());} }
    private void showHistory(CommandSender s) { try { if(!historyFile.exists()){s.sendMessage("No donations yet.");return;} List<String> lines=Files.readAllLines(historyFile.toPath()); s.sendMessage(color("&6Donation history (latest 10):")); for(int i=Math.max(1,lines.size()-10);i<lines.size();i++) s.sendMessage(color("&7"+lines.get(i))); }catch(IOException e){s.sendMessage("Could not read history.");} }
    private void notifyDonation(String player,double amount) { long now=System.currentTimeMillis(), cd=getConfig().getLong("settings.notification-cooldown-seconds",2)*1000; if(now-lastNotice.getOrDefault(UUID.nameUUIDFromBytes(player.getBytes()),0L)<cd)return; lastNotice.put(UUID.nameUUIDFromBytes(player.getBytes()),now); String name=getConfig().getBoolean("settings.hide-donor-name")?"A player":player, amt=getConfig().getBoolean("settings.hide-amount")?"a donation":money(amount); String audience=getConfig().getString("notifications.audience","ALL"); for(Player p:Bukkit.getOnlinePlayers()){ boolean show=audience.equalsIgnoreCase("ALL") || (audience.equalsIgnoreCase("DONOR")&&p.getName().equalsIgnoreCase(player)) || (audience.equalsIgnoreCase("PERMISSION")&&p.hasPermission(getConfig().getString("notifications.permission","nulldonations.notify"))); if(show){ p.sendMessage(color(getConfig().getString("notifications.chat")).replace("{player}",name).replace("{amount}",amt)); try{p.playSound(p.getLocation(),Sound.valueOf(getConfig().getString("notifications.sound","ENTITY_PLAYER_LEVELUP")),0.7f,1.2f);}catch(Exception ignored){} if(!getConfig().getString("notifications.title","").isBlank()) p.sendTitle(color(getConfig().getString("notifications.title")),color(getConfig().getString("notifications.subtitle")).replace("{player}",name).replace("{amount}",amt),5,35,10); } } }
    private void openMenu(Player p) { Inventory inv=Bukkit.createInventory(null,27,color("&8NullDonations Admin")); add(inv,11,Material.GOLD_INGOT,"&6Donation statistics",List.of("&7View recent donations")); add(inv,13,Material.CHEST,"&bGiveaways",List.of("&7Create and manage giveaways via /nd")); add(inv,15,enabled?Material.LIME_DYE:Material.GRAY_DYE,enabled?"&aDonations enabled":"&cDonations paused",List.of("&7Click to toggle")); add(inv,22,Material.PAPER,"&eReload config",List.of("&7Reload configuration")); p.openInventory(inv); }
    private void add(Inventory inv,int slot,Material mat,String name,List<String> lore){ItemStack it=new ItemStack(mat);ItemMeta m=it.getItemMeta();m.setDisplayName(color(name));m.setLore(lore.stream().map(this::color).toList());it.setItemMeta(m);inv.setItem(slot,it);}
    @EventHandler public void onClick(InventoryClickEvent e){ if(!(e.getWhoClicked() instanceof Player p)||e.getView().getTitle()==null||!ChatColor.stripColor(e.getView().getTitle()).equals("NullDonations Admin"))return; e.setCancelled(true); if(!p.hasPermission("nulldonations.admin"))return; switch(e.getRawSlot()){case 15->{enabled=!enabled;getConfig().set("settings.enabled",enabled);saveConfig();openMenu(p);}case 22->{reloadConfig();enabled=getConfig().getBoolean("settings.enabled",true);setupEconomy();openMenu(p);}case 11->showHistory(p);default->{}} }
    private void loadGiveaways(){ if(!giveawayFile.exists())return; YamlConfiguration y=YamlConfiguration.loadConfiguration(giveawayFile); for(String key:y.getKeys(false)){try{UUID id=UUID.fromString(key);Giveaway g=new Giveaway(id,y.getString(key+".prize","Prize"),y.getInt(key+".winners",1),y.getLong(key+".endAt"));for(String s:y.getStringList(key+".entries"))g.entries.add(UUID.fromString(s));giveaways.put(id,g);}catch(Exception ex){getLogger().warning("Skipping invalid giveaway "+key);} } }
    private void saveGiveaways(){ YamlConfiguration y=new YamlConfiguration();for(Giveaway g:giveaways.values()){String k=g.id.toString();y.set(k+".prize",g.prize);y.set(k+".winners",g.winners);y.set(k+".endAt",g.endAt);y.set(k+".entries",g.entries.stream().map(UUID::toString).toList());}try{y.save(giveawayFile);}catch(IOException e){getLogger().severe("Could not save giveaways: "+e.getMessage());} }
    @Override public List<String> onTabComplete(CommandSender s,Command c,String a,String[] args){ if(args.length==1)return Arrays.asList("help","menu","toggle","reload","history","create","enter","end","cancel").stream().filter(x->x.startsWith(args[0].toLowerCase())).toList(); return List.of(); }
    private static final class Giveaway { final UUID id; final String prize; final int winners; final long endAt; final Set<UUID> entries=new LinkedHashSet<>(); boolean ended; Giveaway(UUID id,String prize,int winners,long endAt){this.id=id;this.prize=prize;this.winners=winners;this.endAt=endAt;} }
}
