# Assinatura do canal Jogoteca Nova

Android package: br.com.limalabs.jogoteca.app. O pacote br.com.limalabs.jogoteca.stable, da v0.2.2, permanece independente. A primeira instalação não importa dados do antigo aplicativo.

1. O dono gera um PKCS12 fora do repositório (alias jogoteca) e conserva backup criptografado e a senha em um gerenciador.
2. Em Settings → Environments, configure release com aprovação manual e limite aos tags escolhidos app-v*. Proteja criação e alteração dessas tags com as regras do repositório. Nunca use os segredos como repository secrets.
3. Defina os environment secrets JOGOTECA_KEYSTORE_BASE64 e JOGOTECA_KEYSTORE_PASSWORD.
4. Recomendado: calcule a impressão digital SHA-256 do certificado público e configure a variável do ambiente JOGOTECA_CERT_SHA256. No Windows, exporte o certificado com keytool -exportcert -alias jogoteca -keystore seu-arquivo.p12 -file jogoteca.cer e confira com Get-FileHash jogoteca.cer -Algorithm SHA256. O .cer é público; nunca coloque o .p12 ou a senha no Git.
5. Após mesclar e validar a versão, crie uma tag protegida app-vX.Y.Z para o mesmo commit aprovado. Dispare manualmente “Sign Jogoteca release candidate” nessa tag com o número da execução Android verde da main no mesmo commit. O workflow assina o APK de candidato, verifica pacote, versão, certificado e gera checksum. Ele não cria nem publica Release.
6. Para uma publicação autorizada, use a tag app-vX.Y.Z e o arquivo Jogoteca.apk, sem trocar o pacote ou a chave. O atualizador da 0.2.2 ignora essas tags; o novo app aceita somente o canal app-v. A versão nova é instalada manualmente na primeira vez.
