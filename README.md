# Magnata Plugin

Plugin para PaperMC que gerencia automaticamente o jogador mais rico do servidor, atribuindo grupos e recompensas especiais.

**Desenvolvido por:** pedrodalben

## Características

- ✅ Verificação automática do jogador mais rico
- ✅ Integração com LuckPerms para gerenciamento de grupos
- ✅ Sistema de recompensas configurável
- ✅ Suporte a MySQL e FlatFile para histórico
- ✅ PlaceholderAPI para integração com outros plugins
- ✅ Mensagens e títulos personalizáveis
- ✅ Integração com CarbonChat via MiniMessage
- ✅ **Sistema de Localização** (pt-BR e en-US)
- ✅ **Integração com bStats** para métricas
- ✅ **TabCompleter** avançado para comandos
- ✅ **Detecção inteligente de dependências**
- ✅ **Mensagens de erro amigáveis**
- ✅ **Formatação de dinheiro** com separadores de milhares
- ✅ **Otimização de mensagens** - só mostra quando realmente mudar

## Dependências Obrigatórias

- **Paper 1.21+**
- **Vault** (para economia)
- **LuckPerms** (para grupos)
- **PlaceholderAPI** (para placeholders)

## Dependências Opcionais

- **CarbonChat** (para chat formatado)
- **MySQL** (para armazenamento avançado)

## Instalação

1. Baixe o arquivo `.jar` do plugin
2. Coloque na pasta `plugins/` do seu servidor
3. Certifique-se de que todas as dependências estão instaladas
4. Reinicie o servidor
5. Configure o arquivo `config.yml` conforme necessário

## Configuração

### config.yml

```yaml
# Configuração de idioma (pt-BR ou en-US)
locale: pt-BR

# Configurações de rede para múltiplos servidores
network:
  enabled: false                    # Habilitar modo rede
  server-name: "lobby"              # Nome único deste servidor na rede
  relay-broadcasts: true            # Retransmitir broadcasts de outros servidores
  sync-interval-seconds: 30         # Intervalo de sincronização entre servidores
  global-check-only: true           # Apenas um servidor faz verificação global

storage:
  type: flatfile       # flatfile ou mysql (OBRIGATÓRIO mysql para rede)
  mysql:
    host: localhost
    port: 3306
    database: magnata_db
    username: root
    password: "senha"

update_interval_minutes: 5

luckperms:
  group: magnata
  add_commands:
    - "lp user {player} parent add {group}"
  remove_commands:
    - "lp user {player} parent remove {group}"

rewards:
  on_gain_commands:
    - "give {player} diamond 5"
    - "eco give {player} 1000"
  on_loss_commands:
    - "eco take {player} 500"
    - "say {player} deixou de ser Magnata!"

broadcast:
  enabled: true
  messages:
    on_change:
      - "&6[Magnata] &eO novo Magnata é &a%magnata_player% &ecom $%magnata_balance%!"
    on_remove:
      - "&c%old_magnata% não é mais Magnata..."
  titles:
    on_change:
      title: "<gold>Você é o Magnata!</gold>"
      subtitle: "<yellow>Saldo: $%magnata_balance%</yellow>"
    on_remove:
      title: "<red>Você perdeu o título de Magnata</red>"
      subtitle: "<gray>Boa sorte na próxima!</gray>"

history:
  enabled: true
  flatfile-folder: plugins/Magnata/history

placeholders:
  tag: "<gold>[Magnata]</gold>"
```

## Comandos

- `/magnata current` - Mostra o Magnata atual
- `/magnata history <jogador>` - Mostra histórico de um jogador
- `/magnata help` - Mostra ajuda dos comandos
- `/magnata force` - Força verificação imediata (admin)
- `/magnata reload` - Recarrega a configuração (admin)

**Nota:** Todos os comandos possuem TabCompleter inteligente para facilitar o uso.

## Permissões

- `magnata.admin` - Permite usar comandos administrativos
- `magnata.use` - Permite usar comandos básicos

## Placeholders

- `%magnata_player%` - Nome do jogador Magnata atual
- `%magnata_balance%` - Saldo do Magnata atual
- `%magnata_tag%` - Tag formatada em MiniMessage

## Sistema de Localização

O plugin suporta múltiplos idiomas através de arquivos de locale:

- **pt-BR.yml** - Português Brasileiro (padrão)
- **en-US.yml** - Inglês Americano

### Configuração de Idioma

No `config.yml`, defina o idioma desejado:

```yaml
locale: pt-BR  # ou en-US
```

### Personalização de Mensagens

Você pode editar os arquivos em `plugins/Magnata/locale/` para personalizar todas as mensagens do plugin, incluindo:

- Mensagens de comandos
- Mensagens de erro
- Broadcasts
- Títulos
- Logs do sistema

## Métricas e Analytics (bStats)

O plugin coleta métricas anônimas para ajudar no desenvolvimento:

- **Tipo de storage** usado (flatfile/mysql)
- **Idioma** configurado
- **Número de mudanças** de Magnata por dia
- **Dependências** habilitadas

Essas métricas são completamente anônimas e ajudam a entender como o plugin é usado.

## Detecção Inteligente de Dependências

O plugin detecta automaticamente as dependências disponíveis:

- ✅ **Vault obrigatório** - Plugin desabilita se não encontrado
- ⚠️ **LuckPerms opcional** - Funcionalidades de grupo desabilitadas se ausente
- ⚠️ **PlaceholderAPI opcional** - Placeholders não funcionam se ausente

### Logs de Dependências

O plugin informa no console quais dependências estão disponíveis:

```
[INFO] Magnata Plugin habilitado com sucesso!
[WARN] LuckPerms não encontrado! Funcionalidades de grupos desabilitadas.
[INFO] PlaceholderAPI encontrado! Placeholders habilitados.
```

## 🌐 Configuração para Rede de Servidores

O plugin Magnata suporta **rede de servidores** com sincronização automática via MySQL. Isso é essencial quando você tem múltiplos servidores (Lobby, Survival, Creative, etc.) e quer que o Magnata seja consistente em toda a rede.

### ⚙️ Configuração de Rede

#### 1. **Pré-requisitos**
- ✅ **MySQL obrigatório** - Vault já deve estar sincronizado via MySQL
- ✅ **LuckPerms sincronizado** - Para grupos funcionarem em toda a rede
- ✅ **Mesmo banco de dados** - Todos os servidores devem usar o mesmo MySQL

#### 2. **Configuração do config.yml**

```yaml
# Habilitar modo rede
network:
  enabled: true                     # IMPORTANTE: true para rede
  server-name: "lobby"              # Nome ÚNICO para cada servidor
  relay-broadcasts: true            # Retransmitir mensagens de outros servidores
  sync-interval-seconds: 30         # Sincronização a cada 30 segundos
  global-check-only: true           # Apenas um servidor verifica globalmente

# MySQL OBRIGATÓRIO para rede
storage:
  type: mysql                       # DEVE ser mysql
  mysql:
    host: "mysql.exemplo.com"
    port: 3306
    database: "magnata_network"     # Mesmo banco para todos os servidores
    username: "magnata_user"
    password: "senha_segura"
```

#### 3. **Configuração por Servidor**

**Servidor Principal (ex: Lobby):**
```yaml
network:
  enabled: true
  server-name: "lobby"              # Nome único
  global-check-only: true           # Este servidor faz verificação global
```

**Servidores Secundários (ex: Survival, Creative):**
```yaml
network:
  enabled: true
  server-name: "survival"           # Nome único para cada um
  global-check-only: false          # Não fazem verificação, apenas sincronizam
```

### 🔄 Como Funciona a Sincronização

1. **Verificação Global**: Apenas um servidor (configurado com `global-check-only: true`) verifica quem é o mais rico
2. **Lock Distribuído**: Sistema de locks previne conflitos entre servidores
3. **Estado Global**: Todos os servidores mantêm o mesmo estado via MySQL
4. **Comunicação**: Mensagens entre servidores para sincronização instantânea
5. **Broadcasts**: Mensagens podem ser retransmitidas para todos os servidores

### 📋 Comandos de Rede

Comandos adicionais disponíveis para administradores:

```bash
/magnata network status      # Mostra status da rede
/magnata network sync        # Força sincronização imediata
/magnata network economy     # Estatísticas de economia da rede
/magnata network top [N]     # Top N jogadores mais ricos da rede (padrão: 10)
```

#### Exemplos de Uso:

```bash
/magnata network top 5       # Top 5 jogadores mais ricos
/magnata network top 25      # Top 25 jogadores mais ricos
/magnata network economy     # Mostra estatísticas completas da economia
```

### 🔧 Tabelas MySQL Criadas

O plugin cria automaticamente estas tabelas para rede:

- `magnata_global_state` - Estado atual do Magnata na rede
- `magnata_locks` - Sistema de locks distribuídos
- `magnata_network_messages` - Comunicação entre servidores
- `magnata_history` - Histórico unificado (já existente)

### ⚠️ Considerações Importantes

1. **~~Vault Sincronizado~~**: ❌ **NÃO é mais necessário!** O plugin agora funciona com qualquer plugin de economia
2. **Plugin de Economia**: Funciona com CoinsEngine, EssentialsX, CMI, UltimateEconomy, etc.
3. **LuckPerms Sincronizado**: Para que os grupos funcionem corretamente
4. **Nomes Únicos**: Cada servidor deve ter um `server-name` único
5. **Redis ou MySQL**: Para comunicação entre servidores (Redis recomendado)
6. **Um Verificador**: Apenas um servidor deve ter `global-check-only: true`

### 🔄 **Nova Funcionalidade: Economia Distribuída**

O plugin agora **coleta saldos de TODOS os servidores** e determina o mais rico globalmente, independente do plugin de economia usado:

- ✅ **CoinsEngine** - Funciona perfeitamente
- ✅ **EssentialsX Economy** - Funciona perfeitamente
- ✅ **CMI Economy** - Funciona perfeitamente
- ✅ **UltimateEconomy** - Funciona perfeitamente
- ✅ **Qualquer plugin que use Vault** - Funciona perfeitamente

### 🚀 Exemplo de Configuração Completa

**Rede com 3 servidores:**

**Lobby (Verificador Principal):**
```yaml
network:
  enabled: true
  server-name: "lobby"
  global-check-only: true
  sync-interval-seconds: 30
```

**Survival:**
```yaml
network:
  enabled: true
  server-name: "survival"
  global-check-only: false
  sync-interval-seconds: 30
```

**Creative:**
```yaml
network:
  enabled: true
  server-name: "creative"
  global-check-only: false
  sync-interval-seconds: 30
```

### 📊 Logs de Rede

O plugin fornece logs detalhados sobre a sincronização:

```
[INFO] Modo rede habilitado para servidor: lobby
[INFO] Tarefas de rede iniciadas (sincronização a cada 30s)
[INFO] Magnata alterado em survival: PlayerX ($50000.00)
[INFO] Estado sincronizado com rede: Magnata atual é PlayerX (atualizado por survival)
```

## Integração com CarbonChat

Para usar o plugin com CarbonChat, configure os placeholders no arquivo de configuração do CarbonChat:

### Exemplo de configuração CarbonChat:

```yaml
formats:
  default:
    priority: 0
    parts:
      - text: "%magnata_tag% "
        hover_text: "Jogador mais rico do servidor!"
      - text: "%player_displayname%"
      - text: ": "
      - text: "%message%"
```

### Configuração de Grupos no CarbonChat:

```yaml
groups:
  magnata:
    priority: 100
    prefix: "%magnata_tag% "
    suffix: ""
```

## Compilação

Para compilar o plugin:

```bash
mvn clean package
```

O arquivo `.jar` será gerado em `target/magnata-plugin-1.0.0.jar`

## Suporte

Para suporte e relatórios de bugs, abra uma issue no repositório do projeto.

## Licença

Este projeto está licenciado sob a licença MIT.
